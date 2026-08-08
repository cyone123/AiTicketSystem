from __future__ import annotations

import argparse
import json
from collections.abc import Mapping, Sequence
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from benchmark.common.artifacts import write_json_atomic

from .matrix import DEFAULT_MATRIX, load_matrix
from .statistics import aggregate_group, contribution_comparisons, load_round


def _fmt(value: Any, digits: int = 2) -> str:
    if value is None:
        return "N/A"
    if isinstance(value, float):
        return f"{value:.{digits}f}"
    return str(value)


def build_suite_summary(results_root: Path, matrix_path: Path = DEFAULT_MATRIX) -> dict[str, Any]:
    matrix = load_matrix(matrix_path)
    groups: dict[str, Any] = {}
    for group in matrix.groups:
        candidates: list[Path] = []
        for manifest_path in results_root.rglob("manifest.json") if results_root.exists() else []:
            try:
                payload = json.loads(manifest_path.read_text(encoding="utf-8"))
            except (OSError, json.JSONDecodeError):
                continue
            parameters = payload.get("parameters") or {}
            if (parameters.get("group") or {}).get("id") == group.id:
                candidates.append(manifest_path.parent)
        if candidates:
            groups[group.id] = aggregate_group(group, [load_round(path) for path in sorted(set(candidates))])
    comparisons = contribution_comparisons(groups)
    return {
        "schemaVersion": "1.0", "generatedAtUtc": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
        "resultsRoot": str(results_root.resolve()), "matrix": str(matrix_path.resolve()),
        "groups": groups, "comparisons": comparisons,
        "limitations": [
            "Adjacent A0-A4 deltas are sequential and order-dependent, not independent causal shares.",
            "Cumulative embeddingDurationMs is auxiliary work time and never a throughput denominator.",
            "Controlled Mock absolute throughput is not third-party provider capacity.",
            "Batch P95 is withheld unless at least 20 valid batch samples exist.",
        ],
    }


def _candidate(summary: Mapping[str, Any]) -> tuple[str | None, list[str]]:
    groups = summary.get("groups") or {}
    a0, a4 = groups.get("A0"), groups.get("A4")
    reasons: list[str] = []
    if not a0 or not a4:
        return None, ["A0/A4 validated evidence is incomplete"]
    for group in (a0, a4):
        eligibility = group.get("eligibility") or {}
        if not eligibility.get("eligible"):
            reasons.extend(f"{group['group']['id']}: {reason}" for reason in eligibility.get("reasons") or [])
    comparison = next((item for item in summary.get("comparisons") or [] if item.get("label") == "A0→A4"), None)
    if reasons or not comparison or not comparison.get("available"):
        return None, reasons or ["A0→A4 comparison is unavailable"]
    mode = a4["eligibility"]["evidenceLabel"]
    corpus_facts = a4["group"]["corpus"]
    duration0 = a0["durationMs"]["median"]
    duration4 = a4["durationMs"]["median"]
    throughput0 = a0["throughputChunksPerSecond"]["median"]
    throughput4 = a4["throughputChunksPerSecond"]["median"]
    rss = a4.get("resources", {}).get("rssPeakBytes")
    rss_text = f"{rss / 1048576:.1f} MiB" if rss else "N/A"
    wording = (
        f"在 {corpus_facts} 可复现基准集（{mode}）上，通过有界并发 Embedding 与 PgVector 批量写，"
        f"将批量索引墙钟中位数从 {duration0/1000:.2f}s 降至 {duration4/1000:.2f}s "
        f"（下降 {comparison['durationReduction']:.1%}），吞吐由 {throughput0:.2f} 提升至 "
        f"{throughput4:.2f} chunks/s；在 ready-version 正确性门禁下成功率 100%，峰值 RSS {rss_text}。"
    )
    return wording, []


def render_markdown(summary: Mapping[str, Any]) -> str:
    lines = ["# 文档索引管线基准报告", "", f"> 生成时间：{summary.get('generatedAtUtc')}",
             "> 所有数字仅来自通过 correctness.json 门禁的 measured rounds。", "",
             "## 实验组汇总", "",
             "| 组 | 证据模式 | 有效轮次 | 墙钟中位数(ms) | 吞吐中位数(chunks/s) | CV | 文档P95(ms) | Queue P95(ms) | RSS峰值(MiB) | 稳定/准入 |",
             "|---|---|---:|---:|---:|---:|---:|---:|---:|---|"]
    for group_id, group in sorted((summary.get("groups") or {}).items()):
        rss = group.get("resources", {}).get("rssPeakBytes")
        status = "eligible" if group["eligibility"]["eligible"] else "; ".join(group["eligibility"]["reasons"])
        lines.append(
            f"| {group_id} | {group['eligibility']['evidenceLabel']} | {group['validRoundCount']} | "
            f"{_fmt(group['durationMs']['median'])} | {_fmt(group['throughputChunksPerSecond']['median'])} | "
            f"{_fmt(group['throughputChunksPerSecond']['cv'], 4)} | {_fmt(group['documents']['durationP95Ms'])} | "
            f"{_fmt(group['documents']['queueWaitP95Ms'])} | {_fmt(rss/1048576 if rss else None)} | {status} |"
        )
    if not summary.get("groups"):
        lines.append("| N/A | N/A | 0 | N/A | N/A | N/A | N/A | N/A | N/A | 尚无正式验证工件 |")
    lines.extend(["", "## 配置、语料与模型事实", "",
                  "| 组 | 优先级 | 语料 | 模式 | W | C | Q | F | EB | VB | ES | ESB | P |",
                  "|---|---|---|---|---:|---:|---:|---:|---:|---:|---|---:|---:|"])
    for group_id, summary_group in sorted((summary.get("groups") or {}).items()):
        group = summary_group["group"]
        lines.append(f"| {group_id} | {group['priority']} | {group['corpus']} | {group['model_mode']} | "
                     f"{group['worker_count']} | {group['embedding_concurrency']} | {group['embedding_queue_capacity']} | "
                     f"{group['embedding_max_in_flight_per_document']} | {group['embedding_batch_size']} | "
                     f"{group['vector_write_batch_size']} | {group['elasticsearch_enabled']} | "
                     f"{group['elasticsearch_bulk_batch_size']} | {group['pgvector_pool_size']} |")
    if not summary.get("groups"):
        lines.append("| N/A | N/A | N/A | N/A | N/A | N/A | N/A | N/A | N/A | N/A | N/A | N/A | N/A |")
    lines.extend(["", "## A0–A4 顺序贡献", "",
                  "相邻差值均为受引入顺序影响的“顺序边际贡献”；A0→A4 才是组合改进，不代表独立因果占比。", "",
                  "| 比较 | 口径 | Speedup | 耗时下降 | 吞吐提升 | 并行效率 |",
                  "|---|---|---:|---:|---:|---:|"])
    for item in summary.get("comparisons") or []:
        lines.append(f"| {item['label']} | {item.get('interpretation', 'N/A')} | {_fmt(item.get('speedup'))} | "
                     f"{_fmt(item.get('durationReduction')*100 if item.get('durationReduction') is not None else None)}% | "
                     f"{_fmt(item.get('throughputIncrease')*100 if item.get('throughputIncrease') is not None else None)}% | "
                     f"{_fmt(item.get('parallelEfficiency'))} |")
    if not summary.get("comparisons"):
        lines.append("| N/A | 等待 A0–A4 有效工件 | N/A | N/A | N/A | N/A |")
    lines.extend(["", "## 正确性与可追溯性", ""])
    for group_id, group in sorted((summary.get("groups") or {}).items()):
        links = []
        for path in group.get("sourceArtifacts") or []:
            links.append(f"[{Path(path).name} manifest]({Path(path) / 'manifest.json'})")
            links.append(f"[correctness]({Path(path) / 'correctness.json'})")
        lines.append(f"- {group_id}: " + ", ".join(links))
    if not summary.get("groups"):
        lines.append("- 尚无 measured round 工件；不会填入占位数字。")
    candidate, reasons = _candidate(summary)
    lines.extend(["", "## 简历候选数字", ""])
    if candidate:
        lines.append(f"> {candidate}")
    else:
        lines.append("N/A — " + "; ".join(reasons))
    lines.extend(["", "## 限制", ""] + [f"- {item}" for item in summary.get("limitations") or []])
    lines.extend(["", "## 计划偏差", "",
                  "- 工具实现与冻结计划无指标口径偏差。Q/P 专项矩阵作为 P2 扩展加入；正式执行仍须满足隔离服务、显式确认与真实供应商配额门禁。",
                  "- 报告生成不调用 cleanup；无有效工件时只输出 N/A。", ""])
    return "\n".join(lines)


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Render correctness-gated ingestion benchmark report")
    parser.add_argument("--results-root", type=Path, required=True)
    parser.add_argument("--matrix", type=Path, default=DEFAULT_MATRIX)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--summary-output", type=Path)
    args = parser.parse_args(argv)
    summary = build_suite_summary(args.results_root.resolve(), args.matrix)
    if args.summary_output:
        write_json_atomic(args.summary_output, summary)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    temporary = args.output.with_suffix(args.output.suffix + ".tmp")
    temporary.write_text(render_markdown(summary), encoding="utf-8")
    temporary.replace(args.output)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
