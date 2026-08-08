from __future__ import annotations

import csv
import json
import math
import statistics
from collections.abc import Mapping, Sequence
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from .models import ExperimentGroup, ReportEligibility


def percentile(values: Sequence[float], probability: float) -> float | None:
    if not values:
        return None
    if not 0 <= probability <= 1:
        raise ValueError("probability must be between zero and one")
    ordered = sorted(float(value) for value in values)
    position = (len(ordered) - 1) * probability
    lower = math.floor(position)
    upper = math.ceil(position)
    if lower == upper:
        return ordered[lower]
    return ordered[lower] + (ordered[upper] - ordered[lower]) * (position - lower)


def coefficient_of_variation(values: Sequence[float]) -> float | None:
    if len(values) < 2:
        return None
    mean = statistics.fmean(values)
    return statistics.pstdev(values) / mean if mean else None


def _parse_timestamp(value: Any) -> datetime | None:
    if not value:
        return None
    text = str(value).replace("Z", "+00:00")
    try:
        return datetime.fromisoformat(text)
    except ValueError:
        try:
            return datetime.strptime(text, "%Y-%m-%d %H:%M:%S").replace(tzinfo=timezone.utc)
        except ValueError:
            return None


def _elapsed_ms(start: Any, end: Any) -> float | None:
    left, right = _parse_timestamp(start), _parse_timestamp(end)
    if left is None or right is None:
        return None
    return max(0.0, (right - left).total_seconds() * 1000)


def load_round(path: Path) -> dict[str, Any]:
    required = ["manifest.json", "batch-result.json", "jobs.json", "correctness.json",
                "expected-chunks.json", "ingestion-log-summary.json"]
    missing = [name for name in required if not (path / name).exists()]
    if missing:
        return {"path": str(path), "valid": False, "reason": f"missing artifacts: {', '.join(missing)}"}
    manifest = json.loads((path / "manifest.json").read_text(encoding="utf-8"))
    batch = json.loads((path / "batch-result.json").read_text(encoding="utf-8"))
    jobs = json.loads((path / "jobs.json").read_text(encoding="utf-8"))
    correctness = json.loads((path / "correctness.json").read_text(encoding="utf-8"))
    expected = json.loads((path / "expected-chunks.json").read_text(encoding="utf-8"))
    log_summary = json.loads((path / "ingestion-log-summary.json").read_text(encoding="utf-8"))
    parameters = manifest.get("parameters") or {}
    measured = bool(parameters.get("measured"))
    formal_eligible = bool(parameters.get("formalEligible", True))
    duration_ms = float(batch.get("wallClockDurationMs") or batch.get("runnerDurationMs") or 0)
    chunks = sum(int(value) for value in expected.values())
    document_durations = [float(item["ingestionDurationMs"]) for item in log_summary.get("documents") or []
                          if item.get("ingestionDurationMs") is not None]
    queue_waits = [value for value in (
        _elapsed_ms(job.get("createTime"), job.get("startedAt")) for job in jobs
    ) if value is not None]
    resources: list[dict[str, Any]] = []
    resource_path = path / "resources.csv"
    if resource_path.exists():
        with resource_path.open("r", encoding="utf-8-sig", newline="") as stream:
            resources = list(csv.DictReader(stream))
    numeric = lambda field: [float(row[field]) for row in resources if row.get(field) not in {None, ""}]
    valid = measured and formal_eligible and bool(correctness.get("passed") and correctness.get("performanceIncluded")) and duration_ms > 0 and chunks > 0
    return {
        "path": str(path), "valid": valid, "measured": measured,
        "reason": None if valid else ("warm-up excluded" if not measured else
                                      "non-formal smoke excluded" if not formal_eligible else
                                      "correctness/performance gate failed"),
        "manifest": manifest, "batch": batch, "jobs": jobs, "correctness": correctness,
        "logicalRoundId": parameters.get("experimentId"),
        "durationMs": duration_ms, "chunks": chunks,
        "throughput": chunks / (duration_ms / 1000) if duration_ms else 0,
        "documentDurationsMs": document_durations, "queueWaitsMs": queue_waits,
        "resource": {
            "cpuAverage": statistics.fmean(numeric("processCpuPercent")) if numeric("processCpuPercent") else None,
            "cpuPeak": max(numeric("processCpuPercent"), default=None),
            "rssAverageBytes": statistics.fmean(numeric("rssBytes")) if numeric("rssBytes") else None,
            "rssPeakBytes": max(numeric("rssBytes"), default=None),
            "threadPeak": max(numeric("threadCount"), default=None),
        },
    }


def aggregate_group(group: ExperimentGroup, rounds: Sequence[Mapping[str, Any]]) -> dict[str, Any]:
    logical_counts: dict[str, int] = {}
    for item in rounds:
        logical_id = item.get("logicalRoundId")
        if item.get("valid") and logical_id:
            logical_counts[str(logical_id)] = logical_counts.get(str(logical_id), 0) + 1
    duplicate_ids = {key for key, count in logical_counts.items() if count > 1}
    normalized_rounds: list[Mapping[str, Any]] = []
    for item in rounds:
        if item.get("valid") and str(item.get("logicalRoundId")) in duplicate_ids:
            changed = dict(item)
            changed["valid"] = False
            changed["reason"] = "duplicate logical round evidence requires explicit selection"
            normalized_rounds.append(changed)
        else:
            normalized_rounds.append(item)
    valid = [item for item in normalized_rounds if item.get("valid")]
    durations = [float(item["durationMs"]) for item in valid]
    throughputs = [float(item["throughput"]) for item in valid]
    document_durations = [value for item in valid for value in item.get("documentDurationsMs", [])]
    queue_waits = [value for item in valid for value in item.get("queueWaitsMs", [])]
    resource_values = lambda field: [float(item["resource"][field]) for item in valid
                                     if item.get("resource", {}).get(field) is not None]
    cv = coefficient_of_variation(throughputs)
    unstable = cv is not None and cv > 0.05
    required_samples = 3 if group.model_mode == "real" else 5
    reasons: list[str] = []
    if len(valid) < required_samples:
        reasons.append(f"requires {required_samples} valid measured rounds; found {len(valid)}")
    if unstable:
        reasons.append("throughput CV exceeds 5%; expand this group to 10 measured rounds")
    if any(not (item.get("manifest") and item.get("correctness")) for item in valid):
        reasons.append("manifest or correctness evidence is incomplete")
    evidence_label = "真实 Embedding API 证据" if group.model_mode == "real" else "可控 Mock Embedding 基准"
    eligibility = ReportEligibility(not reasons, tuple(reasons), evidence_label)
    return {
        "group": group.to_dict(), "roundCount": len(rounds), "validRoundCount": len(valid),
        "excludedRounds": [{"path": item.get("path"), "reason": item.get("reason")} for item in normalized_rounds if not item.get("valid")],
        "durationMs": {"median": statistics.median(durations) if durations else None,
                       "min": min(durations, default=None), "max": max(durations, default=None),
                       "p95": percentile(durations, 0.95) if len(durations) >= 20 else None},
        "throughputChunksPerSecond": {
            "median": statistics.median(throughputs) if throughputs else None,
            "min": min(throughputs, default=None), "max": max(throughputs, default=None), "cv": cv,
        },
        "documents": {"sampleCount": len(document_durations),
                      "durationP50Ms": percentile(document_durations, 0.50),
                      "durationP95Ms": percentile(document_durations, 0.95),
                      "queueWaitP50Ms": percentile(queue_waits, 0.50),
                      "queueWaitP95Ms": percentile(queue_waits, 0.95)},
        "resources": {"cpuAverage": statistics.fmean(resource_values("cpuAverage")) if resource_values("cpuAverage") else None,
                      "cpuPeak": max(resource_values("cpuPeak"), default=None),
                      "rssAverageBytes": statistics.fmean(resource_values("rssAverageBytes")) if resource_values("rssAverageBytes") else None,
                      "rssPeakBytes": max(resource_values("rssPeakBytes"), default=None),
                      "threadPeak": max(resource_values("threadPeak"), default=None)},
        "unstable": unstable, "recommendMeasuredRounds": 10 if unstable else required_samples,
        "eligibility": {"eligible": eligibility.eligible, "reasons": list(eligibility.reasons),
                        "evidenceLabel": eligibility.evidence_label},
        "sourceArtifacts": [item.get("path") for item in valid],
    }


def compare_groups(baseline: Mapping[str, Any], candidate: Mapping[str, Any], *,
                   label: str, sequential: bool = False, concurrency_multiple: float | None = None) -> dict[str, Any]:
    base_duration = baseline.get("durationMs", {}).get("median")
    candidate_duration = candidate.get("durationMs", {}).get("median")
    base_throughput = baseline.get("throughputChunksPerSecond", {}).get("median")
    candidate_throughput = candidate.get("throughputChunksPerSecond", {}).get("median")
    if not all(value is not None and value > 0 for value in [base_duration, candidate_duration, base_throughput, candidate_throughput]):
        return {"label": label, "available": False, "reason": "missing valid group medians"}
    speedup = float(base_duration) / float(candidate_duration)
    return {
        "label": label, "available": True,
        "interpretation": "sequential marginal contribution (order-dependent)" if sequential else "combined improvement",
        "baseline": baseline["group"]["id"], "candidate": candidate["group"]["id"],
        "speedup": speedup, "durationReduction": 1 - float(candidate_duration) / float(base_duration),
        "throughputIncrease": float(candidate_throughput) / float(base_throughput) - 1,
        "parallelEfficiency": speedup / concurrency_multiple if concurrency_multiple else None,
    }


def contribution_comparisons(groups: Mapping[str, Mapping[str, Any]]) -> list[dict[str, Any]]:
    output: list[dict[str, Any]] = []
    for left, right in zip(("A0", "A1", "A2", "A3"), ("A1", "A2", "A3", "A4")):
        if left in groups and right in groups:
            output.append(compare_groups(groups[left], groups[right], label=f"{left}→{right}", sequential=True))
    if "A0" in groups and "A4" in groups:
        output.append(compare_groups(groups["A0"], groups["A4"], label="A0→A4", sequential=False,
                                     concurrency_multiple=4.0))
    return output
