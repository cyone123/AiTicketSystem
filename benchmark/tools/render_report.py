#!/usr/bin/env python3
"""Render a traceable benchmark Markdown report from experiment artifacts.

The renderer intentionally has no third-party dependencies. Optional inputs may
be omitted; their report sections then contain an explicit ``N/A``.
"""

from __future__ import annotations

import argparse
import csv
import datetime as dt
import json
import math
import re
from pathlib import Path
from typing import Any, Iterable


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_TEMPLATE = ROOT / "report-template.md"
NA = "N/A"


def _display(value: Any) -> str:
    if value is None or value == "":
        return NA
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, float):
        if not math.isfinite(value):
            return NA
        return f"{value:g}"
    if isinstance(value, (dict, list)):
        return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
    return str(value)


def _cell(value: Any) -> str:
    return _display(value).replace("|", "\\|").replace("\n", "<br>")


def _table(headers: list[str], rows: Iterable[Iterable[Any]]) -> str:
    materialized = [list(row) for row in rows]
    if not materialized:
        return NA
    lines = [
        "| " + " | ".join(headers) + " |",
        "| " + " | ".join("---" for _ in headers) + " |",
    ]
    lines.extend("| " + " | ".join(_cell(value) for value in row) + " |" for row in materialized)
    return "\n".join(lines)


def _flatten(value: Any, prefix: str = "") -> list[tuple[str, Any]]:
    rows: list[tuple[str, Any]] = []
    if isinstance(value, dict):
        for key in sorted(value, key=str):
            name = f"{prefix}.{key}" if prefix else str(key)
            rows.extend(_flatten(value[key], name))
    elif isinstance(value, list):
        # A list of scalars is more readable as one value; structured lists retain indices.
        if all(not isinstance(item, (dict, list)) for item in value):
            rows.append((prefix or "value", value))
        else:
            for index, item in enumerate(value):
                rows.extend(_flatten(item, f"{prefix}[{index}]"))
    else:
        rows.append((prefix or "value", value))
    return rows


def _mapping_section(value: Any) -> str:
    if value in (None, {}, []):
        return NA
    return _table(["字段", "值"], _flatten(value))


def _load_json(path: Path) -> Any:
    with path.open("r", encoding="utf-8-sig") as handle:
        return json.load(handle)


def _load_json_or_jsonl(path: Path) -> list[Any]:
    text = path.read_text(encoding="utf-8-sig").strip()
    if not text:
        return []
    try:
        loaded = json.loads(text)
        return loaded if isinstance(loaded, list) else [loaded]
    except json.JSONDecodeError:
        result = []
        for number, line in enumerate(text.splitlines(), 1):
            if line.strip():
                try:
                    result.append(json.loads(line))
                except json.JSONDecodeError as exc:
                    raise ValueError(f"invalid JSONL at {path}:{number}: {exc.msg}") from exc
        return result


def _read_csv(path: Path) -> list[dict[str, str]]:
    with path.open("r", encoding="utf-8-sig", newline="") as handle:
        return list(csv.DictReader(handle))


def _first(mapping: dict[str, Any], *names: str) -> Any:
    for name in names:
        if name in mapping and mapping[name] not in (None, ""):
            return mapping[name]
    return None


def _number(value: Any) -> float | None:
    if value in (None, ""):
        return None
    try:
        number = float(str(value).replace(",", ""))
        return number if math.isfinite(number) else None
    except (TypeError, ValueError):
        return None


def _success_rate(row: dict[str, Any] | None) -> str:
    if not row:
        return NA
    requests = _number(_first(row, "Request Count", "request_count", "requests"))
    failures = _number(_first(row, "Failure Count", "failure_count", "failures"))
    if requests is None or failures is None or requests <= 0:
        return NA
    return f"{(requests - failures) / requests * 100:.2f}%*"


def _row_by_name(rows: list[dict[str, str]], needle: str) -> dict[str, str] | None:
    needle = needle.lower()
    return next((row for row in rows if needle in (row.get("Name") or "").lower()), None)


def _aggregate_row(rows: list[dict[str, str]]) -> dict[str, str] | None:
    return next(
        (row for row in rows if (row.get("Name") or "").strip().lower() in {"aggregated", "total"}),
        None,
    )


def _run_metadata(manifest: dict[str, Any], path: Path) -> dict[str, Any]:
    runs = manifest.get("runs") or manifest.get("locustRuns") or manifest.get("locust_runs") or []
    if isinstance(runs, dict):
        runs = [dict(value, id=key) if isinstance(value, dict) else {"id": key, "value": value}
                for key, value in runs.items()]
    for run in runs if isinstance(runs, list) else []:
        if not isinstance(run, dict):
            continue
        candidate = _first(run, "locustStats", "locust_stats", "statsCsv", "stats_csv", "path", "file")
        if candidate and (Path(str(candidate)).name == path.name or str(candidate) == str(path)):
            return run
    # experiment_manifest.py commonly captures one run per manifest and stores
    # its scenario/concurrency under parameters rather than a runs array.
    parameters = manifest.get("parameters")
    return parameters if isinstance(parameters, dict) else {}


def _inferred_concurrency(path: Path) -> Any:
    match = re.search(r"(?:^|[-_.])(c|u|users?|concurrency)[-_]?(\d+)(?:[-_.]|$)", path.stem, re.I)
    return int(match.group(2)) if match else NA


def _locust_sections(paths: list[Path], manifest: dict[str, Any]) -> tuple[str, str]:
    conversation: list[list[Any]] = []
    tickets: list[list[Any]] = []
    for path in paths:
        rows = _read_csv(path)
        metadata = _run_metadata(manifest, path)
        concurrency = _first(metadata, "concurrency", "users", "userCount", "user_count")
        concurrency = concurrency if concurrency is not None else _inferred_concurrency(path)
        names = " ".join(row.get("Name", "") for row in rows).lower()
        kind = str(_first(metadata, "kind", "type", "scenario") or "").lower()
        is_conversation = "chat" in kind or "conversation" in kind or "/chat" in names
        is_ticket = "ticket" in kind or "/ticket" in names
        if is_conversation:
            close = _row_by_name(rows, "/chat stream-close")
            ttft = _row_by_name(rows, "/chat ttft")
            # Older artifacts may only contain one aggregate row.
            close = close or _aggregate_row(rows)
            conversation.append([
                path.name,
                concurrency,
                _first(close or {}, "Request Count", "request_count"),
                _success_rate(close),
                _first(ttft or {}, "95%", "p95", "p95_ms"),
                _first(close or {}, "95%", "p95", "p95_ms"),
                _first(close or {}, "Requests/s", "requests_per_second", "rps"),
            ])
        if is_ticket:
            total = _aggregate_row(rows)
            tickets.append([
                path.name,
                _first(metadata, "scenario", "kind") or "ticket",
                concurrency,
                _first(total or {}, "Request Count", "request_count"),
                _success_rate(total),
                _first(total or {}, "95%", "p95", "p95_ms"),
                _first(total or {}, "Requests/s", "requests_per_second", "rps"),
            ])
    conversation_table = _table(
        ["Locust CSV", "并发用户", "完成请求", "成功率", "TTFT P95(ms)", "流关闭 P95(ms)", "完成 RPS"],
        conversation,
    )
    if conversation:
        conversation_table += "\n\n\\* 成功率由 CSV 的 `(Request Count - Failure Count) / Request Count` 派生。"
    ticket_table = _table(
        ["Locust CSV", "场景", "并发用户", "请求数", "成功率", "P95(ms)", "RPS"], tickets
    )
    if tickets:
        ticket_table += "\n\n\\* 成功率由 CSV 的 `(Request Count - Failure Count) / Request Count` 派生；业务正确性仍以日志/断言结果为准。"
    return conversation_table, ticket_table


def _unwrap_result(value: Any) -> Any:
    if isinstance(value, dict) and "data" in value and set(value).intersection({"code", "message", "msg"}):
        return value["data"]
    return value


def _resilience_records(values: list[Any], source: Path) -> list[dict[str, Any]]:
    records: list[dict[str, Any]] = []

    def visit(value: Any, context: dict[str, Any]) -> None:
        value = _unwrap_result(value)
        if isinstance(value, list):
            for item in value:
                visit(item, context)
            return
        if not isinstance(value, dict):
            return
        next_context = dict(context)
        for key in ("timestamp", "timestampUtc", "capturedAt", "captured_at", "scenario", "phase", "experimentId", "experiment_id"):
            if key in value:
                next_context[key] = value[key]
        for container in ("snapshots", "models", "resilience", "snapshot"):
            if container in value:
                visit(value[container], next_context)
                return
        # resource_sampler JSONL wraps the controller response in an HTTP capture,
        # whose data may itself be a standard Result {code, data, message}.
        if "data" in value and isinstance(value["data"], (dict, list)):
            visit(value["data"], next_context)
            return
        if "modelId" in value or "model_id" in value:
            records.append({**next_context, **value, "_source": source.name})
            return
        # Controller map response: {"model-a": {snapshot...}, ...}
        for key, item in value.items():
            if isinstance(item, dict) and ("circuitBreakerState" in item or "executionsStarted" in item):
                visit({"modelId": item.get("modelId", key), **item}, next_context)

    for value in values:
        visit(value, {})
    return records


def _resilience_section(paths: list[Path]) -> str:
    records: list[dict[str, Any]] = []
    for path in paths:
        records.extend(_resilience_records(_load_json_or_jsonl(path), path))
    rows = []
    for record in records:
        rows.append([
            record.get("_source"),
            _first(record, "timestamp", "timestampUtc", "capturedAt", "captured_at"),
            _first(record, "scenario", "phase"),
            _first(record, "modelId", "model_id"),
            _first(record, "circuitBreakerState", "circuit_breaker_state", "state"),
            _first(record, "executionsStarted", "executions_started"),
            _first(record, "successfulExecutions", "successful_executions"),
            _first(record, "failedExecutions", "failed_executions"),
            _first(record, "retryEvents", "retry_events"),
            _first(record, "timeoutEvents", "timeout_events"),
            _first(record, "shortCircuitedEvents", "short_circuited_events"),
            _first(record, "fallbackTriggers", "fallback_triggers"),
            _first(record, "stateTransitions", "state_transitions"),
        ])
    return _table(
        ["来源", "时间", "场景/阶段", "模型", "熔断状态", "执行", "成功", "失败", "重试", "超时", "快速拒绝", "降级", "状态迁移"],
        rows,
    )


def _resource_section(paths: list[Path]) -> str:
    rows: list[list[Any]] = []
    ignored = {
        "timestamp", "timestampUtc", "time", "captured_at", "capturedAt",
        "experiment_id", "experimentId", "sample", "pid",
    }
    for path in paths:
        samples = _read_csv(path)
        if not samples:
            continue
        for column in samples[0]:
            if column in ignored or column.lower().endswith(("_id", "_at")):
                continue
            values = [_number(sample.get(column)) for sample in samples]
            numeric = [value for value in values if value is not None]
            if numeric:
                rows.append([path.name, column, max(numeric), len(numeric)])
    table = _table(["资源 CSV", "指标", "观测峰值", "有效样本数"], rows)
    if rows:
        table += "\n\n峰值为对应 CSV 列有效数值样本的 `max`，单位沿用列名，不进行单位猜测或换算。"
    return table


def _input_inventory(
    manifest_path: Path | None,
    locust_paths: list[Path],
    log_path: Path | None,
    resource_paths: list[Path],
    resilience_paths: list[Path],
) -> str:
    rows = [
        ["run manifest", manifest_path or NA, "已加载" if manifest_path else NA],
        ["Locust stats CSV", ", ".join(map(str, locust_paths)) or NA, f"{len(locust_paths)} 个" if locust_paths else NA],
        ["日志聚合 JSON", log_path or NA, "已加载" if log_path else NA],
        ["资源 CSV", ", ".join(map(str, resource_paths)) or NA, f"{len(resource_paths)} 个" if resource_paths else NA],
        ["resilience JSON/JSONL", ", ".join(map(str, resilience_paths)) or NA, f"{len(resilience_paths)} 个" if resilience_paths else NA],
    ]
    return _table(["输入", "路径", "状态"], rows)


def render_report(
    *,
    template_path: Path = DEFAULT_TEMPLATE,
    manifest_path: Path | None = None,
    locust_paths: list[Path] | None = None,
    log_path: Path | None = None,
    resource_paths: list[Path] | None = None,
    resilience_paths: list[Path] | None = None,
) -> str:
    locust_paths = locust_paths or []
    resource_paths = resource_paths or []
    resilience_paths = resilience_paths or []
    manifest = _load_json(manifest_path) if manifest_path else {}
    if not isinstance(manifest, dict):
        raise ValueError("run manifest must be a JSON object")
    log_summary = _load_json(log_path) if log_path else None
    conversation, ticket = _locust_sections(locust_paths, manifest)
    generated_at = _first(manifest, "generatedAt", "generatedAtUtc", "generated_at", "endedAt", "ended_at")
    if generated_at is None:
        generated_at = dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds")
    replacements = {
        "TITLE": _first(manifest, "title", "name") or "Benchmark 正式实验报告",
        "GENERATED_AT": generated_at,
        "INPUTS": _input_inventory(manifest_path, locust_paths, log_path, resource_paths, resilience_paths),
        "ENVIRONMENT": _mapping_section(manifest.get("environment") or {
            key: manifest[key] for key in ("git", "system", "runtimes") if key in manifest
        }),
        "METHODOLOGY": _mapping_section(
            manifest.get("methodology") or manifest.get("method") or manifest.get("parameters")
        ),
        "VALIDITY": _mapping_section(manifest.get("validity") or manifest.get("validityChecks") or manifest.get("validity_checks")),
        "CONVERSATION": conversation,
        "FAULT_INJECTION": _resilience_section(resilience_paths),
        "TICKET": ticket,
        "LOG_SUMMARY": _mapping_section(log_summary),
        "RESOURCE_PEAKS": _resource_section(resource_paths),
        "CONCLUSIONS": _mapping_section(manifest.get("conclusions") or manifest.get("conclusion")),
        "RESUME_CANDIDATES": _mapping_section(
            manifest.get("resumeCandidates") or manifest.get("resume_candidates") or manifest.get("resumeCandidateMetrics")
        ),
    }
    text = template_path.read_text(encoding="utf-8")
    for key, value in replacements.items():
        text = text.replace("{{" + key + "}}", str(value))
    unresolved = sorted(set(re.findall(r"\{\{[A-Z0-9_]+\}\}", text)))
    if unresolved:
        raise ValueError(f"unresolved template placeholders: {', '.join(unresolved)}")
    return text.rstrip() + "\n"


def _paths(values: list[str] | None) -> list[Path]:
    return [Path(value) for value in values or []]


def main() -> None:
    parser = argparse.ArgumentParser(description="Render a benchmark Markdown report")
    parser.add_argument("--manifest", type=Path, help="run manifest JSON")
    parser.add_argument("--locust-stats", action="append", default=[], metavar="CSV", help="Locust *_stats.csv; repeatable")
    parser.add_argument("--log-summary", type=Path, help="aggregated ChatMetrics JSON")
    parser.add_argument("--resources", action="append", default=[], metavar="CSV", help="resource samples CSV; repeatable")
    parser.add_argument("--resilience", action="append", default=[], metavar="JSON", help="resilience JSON/JSONL; repeatable")
    parser.add_argument("--template", type=Path, default=DEFAULT_TEMPLATE)
    parser.add_argument("--output", type=Path, help="output Markdown; stdout when omitted")
    args = parser.parse_args()

    report = render_report(
        template_path=args.template,
        manifest_path=args.manifest,
        locust_paths=_paths(args.locust_stats),
        log_path=args.log_summary,
        resource_paths=_paths(args.resources),
        resilience_paths=_paths(args.resilience),
    )
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(report, encoding="utf-8")
    else:
        print(report, end="")


if __name__ == "__main__":
    main()
