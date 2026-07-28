from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any

from .metrics import threshold_result


def build_report(baseline: dict[str, Any], candidate: dict[str, Any], thresholds: dict[str, float]) -> dict[str, Any]:
    baseline_metrics = baseline.get("aggregateMetrics") or baseline.get("metrics") or {}
    candidate_metrics = candidate.get("aggregateMetrics") or candidate.get("metrics") or {}
    deltas = {
        key: candidate_metrics.get(key, 0.0) - baseline_metrics.get(key, 0.0)
        for key in sorted(set(baseline_metrics) | set(candidate_metrics))
        if isinstance(candidate_metrics.get(key, baseline_metrics.get(key)), (int, float))
    }
    gate = threshold_result(candidate_metrics, thresholds)
    return {
        "baselineRunId": baseline.get("id"),
        "candidateRunId": candidate.get("id"),
        "baselineMetrics": baseline_metrics,
        "candidateMetrics": candidate_metrics,
        "metricDeltas": deltas,
        "gate": gate,
    }


def load_json(path: str) -> dict[str, Any]:
    return json.loads(Path(path).read_text(encoding="utf-8"))


def main() -> None:
    parser = argparse.ArgumentParser(description="Build machine-readable RAG regression report")
    parser.add_argument("--baseline", required=True)
    parser.add_argument("--candidate", required=True)
    parser.add_argument("--thresholds", default="")
    parser.add_argument("--output", default="")
    args = parser.parse_args()

    thresholds = load_json(args.thresholds) if args.thresholds else {
        "hit_at_k": 0.8,
        "context_recall": 0.7,
        "route_accuracy": 0.9,
        "knowledge_base_route_exact_match": 0.9,
        "knowledge_base_precision": 0.9,
        "knowledge_base_recall": 0.9,
        "max_latency_ms": 30000,
    }
    report = build_report(load_json(args.baseline), load_json(args.candidate), thresholds)
    text = json.dumps(report, ensure_ascii=False, indent=2, sort_keys=True)
    if args.output:
        Path(args.output).write_text(text + "\n", encoding="utf-8")
    else:
        print(text)


if __name__ == "__main__":
    main()
