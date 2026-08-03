"""Aggregate SmartTicket metric log lines into a machine-readable JSON report."""

from __future__ import annotations

import argparse
import json
import math
import re
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterable, Sequence


SCHEMA_VERSION = "1.0"
MAIN_MARKER = "主对话响应指标:"
PERSISTENCE_MARKER = "AI消息附属持久化指标:"
_KEY_PATTERN = re.compile(r"(?:^|,\s*)([A-Za-z][A-Za-z0-9_]*)=")
_TIMESTAMP_PATTERNS = (
    re.compile(r"(?<!\d)(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:[.,]\d+)?(?:Z|[+-]\d{2}:?\d{2})?)"),
    re.compile(r"(?<!\d)(\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}:\d{2}(?:[.,]\d+)?)"),
)
_PREFIX_EXPERIMENT = re.compile(
    r"\bexperimentId(?:=|\s*[:=]\s*)([A-Za-z0-9_.:/-]+)", re.IGNORECASE
)


def parse_iso8601(value: str) -> datetime:
    """Parse an ISO-8601 timestamp, accepting Spring's comma milliseconds."""
    normalized = value.strip().replace(",", ".")
    if normalized.endswith("Z"):
        normalized = normalized[:-1] + "+00:00"
    parsed = datetime.fromisoformat(normalized)
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=timezone.utc)
    return parsed.astimezone(timezone.utc)


def _extract_timestamp(prefix: str) -> datetime | None:
    for pattern in _TIMESTAMP_PATTERNS:
        match = pattern.search(prefix)
        if match:
            try:
                return parse_iso8601(match.group(1))
            except ValueError:
                return None
    return None


def _coerce(value: str) -> Any:
    value = value.strip()
    if value.lower() == "null":
        return None
    if value.lower() in {"true", "false"}:
        return value.lower() == "true"
    if re.fullmatch(r"[-+]?\d+", value):
        return int(value)
    if re.fullmatch(r"[-+]?(?:\d+\.\d*|\d*\.\d+)(?:[eE][-+]?\d+)?", value):
        return float(value)
    return value


def parse_key_values(payload: str) -> dict[str, Any]:
    """Parse comma-delimited key/value logs while allowing commas in values."""
    matches = list(_KEY_PATTERN.finditer(payload))
    result: dict[str, Any] = {}
    for index, match in enumerate(matches):
        end = matches[index + 1].start() if index + 1 < len(matches) else len(payload)
        result[match.group(1)] = _coerce(payload[match.end():end].strip().rstrip(","))
    return result


def parse_metric_line(line: str) -> dict[str, Any] | None:
    marker = MAIN_MARKER if MAIN_MARKER in line else PERSISTENCE_MARKER if PERSISTENCE_MARKER in line else None
    if marker is None:
        return None
    prefix, payload = line.split(marker, 1)
    fields = parse_key_values(payload.strip())
    timestamp = _extract_timestamp(prefix)
    if "experimentId" not in fields:
        match = _PREFIX_EXPERIMENT.search(prefix)
        if match:
            fields["experimentId"] = match.group(1)
    return {
        "type": "mainChat" if marker == MAIN_MARKER else "persistence",
        "timestampUtc": timestamp.isoformat().replace("+00:00", "Z") if timestamp else None,
        "fields": fields,
    }


def iter_metric_records(paths: Sequence[Path]) -> Iterable[dict[str, Any]]:
    for path in paths:
        with path.open("r", encoding="utf-8", errors="replace") as stream:
            for line in stream:
                parsed = parse_metric_line(line)
                if parsed is not None:
                    parsed["source"] = str(path)
                    yield parsed


def filter_records(
    records: Iterable[dict[str, Any]], *, experiment_id: str | None = None,
    scene: str | None = None, model: str | None = None, status: str | None = None,
    start: datetime | None = None, end: datetime | None = None,
) -> list[dict[str, Any]]:
    filtered = []
    for record in records:
        fields = record["fields"]
        timestamp = parse_iso8601(record["timestampUtc"]) if record["timestampUtc"] else None
        models = {fields.get("actualModelId"), fields.get("requestedModelId"), fields.get("modelId")}
        record_status = fields.get("status")
        if record_status is None and "success" in fields:
            record_status = "SUCCESS" if fields["success"] is True else "FAILED"
        if experiment_id is not None and str(fields.get("experimentId")) != experiment_id:
            continue
        if scene is not None and str(fields.get("scene", "")).upper() != scene.upper():
            continue
        if model is not None and model not in models:
            continue
        if status is not None and str(record_status).upper() != status.upper():
            continue
        if start is not None and (timestamp is None or timestamp < start):
            continue
        if end is not None and (timestamp is None or timestamp > end):
            continue
        filtered.append(record)
    return filtered


def _percentile(sorted_values: list[float], percentile: float) -> float:
    if len(sorted_values) == 1:
        return sorted_values[0]
    position = (len(sorted_values) - 1) * percentile
    lower = math.floor(position)
    upper = math.ceil(position)
    if lower == upper:
        return sorted_values[lower]
    fraction = position - lower
    return sorted_values[lower] * (1 - fraction) + sorted_values[upper] * fraction


def _clean_number(value: float) -> int | float:
    return int(value) if value.is_integer() else round(value, 6)


def _error_category(message: Any) -> str:
    if not message:
        return "UNSPECIFIED_FAILURE"
    normalized = str(message).lower()
    if "timeout" in normalized or "timed out" in normalized:
        return "TIMEOUT"
    if "callnotpermitted" in normalized or "circuitbreaker" in normalized or "circuit breaker" in normalized:
        return "CIRCUIT_BREAKER"
    if "streamalreadystarted" in normalized or "stream already started" in normalized:
        return "STREAM_ALREADY_STARTED"
    exception_match = re.search(r"(?:^|\s)([A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)*(?:Exception|Error))(?::|\s|$)", str(message))
    return exception_match.group(1) if exception_match else "OTHER"


def summarize(records: Sequence[dict[str, Any]]) -> dict[str, Any]:
    statuses: Counter[str] = Counter()
    errors: Counter[str] = Counter()
    numeric: dict[str, list[float]] = {}
    success_count = 0
    timestamps = []
    for record in records:
        fields = record["fields"]
        if record.get("timestampUtc"):
            timestamps.append(parse_iso8601(record["timestampUtc"]))
        status = fields.get("status")
        if status is None and "success" in fields:
            status = "SUCCESS" if fields["success"] is True else "FAILED"
        normalized_status = str(status or "UNKNOWN").upper()
        statuses[normalized_status] += 1
        if normalized_status == "SUCCESS":
            success_count += 1
        elif normalized_status == "FAILED":
            errors[_error_category(fields.get("errorMessage"))] += 1
        for name, value in fields.items():
            if isinstance(value, bool) or not isinstance(value, (int, float)):
                continue
            if name.lower().endswith("id") or name in {"userId", "sessionId", "requestId"}:
                continue
            numeric.setdefault(name, []).append(float(value))
    numeric_summary = {}
    for name, values in sorted(numeric.items()):
        ordered = sorted(values)
        numeric_summary[name] = {
            "count": len(ordered),
            "p50": _clean_number(_percentile(ordered, 0.50)),
            "p95": _clean_number(_percentile(ordered, 0.95)),
            "p99": _clean_number(_percentile(ordered, 0.99)),
            "mean": _clean_number(sum(ordered) / len(ordered)),
            "min": _clean_number(ordered[0]),
            "max": _clean_number(ordered[-1]),
        }
    count = len(records)
    window_seconds = (max(timestamps) - min(timestamps)).total_seconds() if len(timestamps) >= 2 else None
    return {
        "count": count,
        "statusCounts": dict(sorted(statuses.items())),
        "successCount": success_count,
        "successRate": round(success_count / count, 6) if count else None,
        "errorCounts": dict(sorted(errors.items())),
        "timeoutCount": errors.get("TIMEOUT", 0),
        "observedStartUtc": min(timestamps).isoformat().replace("+00:00", "Z") if timestamps else None,
        "observedEndUtc": max(timestamps).isoformat().replace("+00:00", "Z") if timestamps else None,
        "observedWindowSeconds": round(window_seconds, 6) if window_seconds is not None else None,
        "throughputPerSecond": round(count / window_seconds, 6) if window_seconds and window_seconds > 0 else None,
        "numericFields": numeric_summary,
    }


def build_report(records: Sequence[dict[str, Any]], sources: Sequence[Path], filters: dict[str, Any]) -> dict[str, Any]:
    main = [record for record in records if record["type"] == "mainChat"]
    persistence = [record for record in records if record["type"] == "persistence"]
    return {
        "schemaVersion": SCHEMA_VERSION,
        "generatedAtUtc": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
        "sources": [str(path) for path in sources],
        "filters": filters,
        "summary": {
            "overall": summarize(records),
            "mainChat": summarize(main),
            "persistence": summarize(persistence),
        },
    }


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("logs", nargs="+", type=Path, help="UTF-8 application log files")
    parser.add_argument("--output", "-o", type=Path, help="Output JSON (stdout when omitted)")
    parser.add_argument("--experiment-id")
    parser.add_argument("--scene")
    parser.add_argument("--model")
    parser.add_argument("--status")
    parser.add_argument("--start", type=parse_iso8601, help="Inclusive ISO-8601 start")
    parser.add_argument("--end", type=parse_iso8601, help="Inclusive ISO-8601 end")
    args = parser.parse_args(argv)
    filters = {
        "experimentId": args.experiment_id,
        "scene": args.scene,
        "model": args.model,
        "status": args.status,
        "startUtc": args.start.isoformat().replace("+00:00", "Z") if args.start else None,
        "endUtc": args.end.isoformat().replace("+00:00", "Z") if args.end else None,
    }
    records = filter_records(iter_metric_records(args.logs), experiment_id=args.experiment_id,
                             scene=args.scene, model=args.model, status=args.status,
                             start=args.start, end=args.end)
    report = build_report(records, args.logs, filters)
    content = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(content, encoding="utf-8")
    else:
        print(content, end="")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
