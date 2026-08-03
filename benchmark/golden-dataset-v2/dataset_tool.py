#!/usr/bin/env python3
"""Validate and import the v2 retrieval-stress evaluation dataset."""

from __future__ import annotations

import argparse
import collections
import hashlib
import importlib.util
import json
import os
import re
import sys
from pathlib import Path
from typing import Any


ROOT = Path(__file__).resolve().parent
BASE_ROOT = ROOT.parent / "golden-dataset-v1"
MANIFEST_PATH = ROOT / "manifest.json"
CASES_PATH = ROOT / "cases.json"
CATALOG_PATH = ROOT / "chunk-catalog.json"
MATRIX_PATH = ROOT / "challenge-matrix.json"
BASE_CASES_PATH = BASE_ROOT / "cases.json"
BASE_MANIFEST_PATH = BASE_ROOT / "manifest.json"
ANCHOR_PATTERN = re.compile(r"\[([A-Z]+(?:-[A-Z]+)*-\d{2})\]")
VALID_ROUTES = {"LOCAL_KB", "TICKET_ESCALATION", "NO_ANSWER"}
VALID_COHORTS = {
    "VECTOR_SEMANTIC",
    "BM25_LEXICAL",
    "HYBRID_COMPLEMENTARY",
    "RERANK_HARD_NEGATIVE",
    "TICKET_ESCALATION",
    "NO_ANSWER",
}


class DatasetError(RuntimeError):
    pass


def load_json(path: Path) -> Any:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise DatasetError(f"无法读取 {path}: {exc}") from exc


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(65536), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def normalize_text(value: str) -> str:
    return re.sub(r"\s+", " ", value or "").strip()


def read_document(path: Path) -> tuple[list[str], dict[str, str]]:
    try:
        text = path.read_text(encoding="utf-8")
    except OSError as exc:
        raise DatasetError(f"无法读取语料文件 {path}: {exc}") from exc
    paragraphs = [normalize_text(item) for item in text.split("\n\n") if normalize_text(item)]
    anchors: dict[str, str] = {}
    errors: list[str] = []
    for index, paragraph in enumerate(paragraphs, start=1):
        if not 50 <= len(paragraph) <= 100:
            errors.append(f"第{index}段长度 {len(paragraph)} 不在 50..100")
        matches = ANCHOR_PATTERN.findall(paragraph)
        if len(matches) != 1 or not paragraph.startswith(f"[{matches[0]}]"):
            errors.append(f"第{index}段证据 Anchor 无效: {paragraph[:50]}")
            continue
        anchor = matches[0]
        if anchor in anchors:
            errors.append(f"证据编号重复: {anchor}")
        anchors[anchor] = paragraph
    if errors:
        raise DatasetError(f"语料校验失败 {path}:\n- " + "\n- ".join(errors))
    return paragraphs, anchors


def load_base_cases(manifest: dict[str, Any]) -> list[dict[str, Any]]:
    base_spec = manifest.get("baseDataset") or {}
    if sha256(BASE_CASES_PATH) != base_spec.get("casesSha256", "").upper():
        raise DatasetError("v1 cases.json 哈希已变化；v2 必须建立在不可变 v1 基线之上")
    if sha256(BASE_MANIFEST_PATH) != base_spec.get("manifestSha256", "").upper():
        raise DatasetError("v1 manifest.json 哈希已变化；请确认 v2 基线没有漂移")
    base_manifest = load_json(BASE_MANIFEST_PATH)
    if (base_manifest.get("dataset") or {}).get("name") != base_spec.get("name"):
        raise DatasetError("v1 基线数据集名称与 v2 manifest 不一致")
    if (base_manifest.get("dataset") or {}).get("version") != base_spec.get("version"):
        raise DatasetError("v1 基线版本与 v2 manifest 不一致")
    base_cases = load_json(BASE_CASES_PATH)
    if len(base_cases) != 50 or [item.get("id") for item in base_cases] != [f"G{i:03d}" for i in range(1, 51)]:
        raise DatasetError("v1 基线案例必须保持 G001..G050 原顺序")
    return base_cases


def document_index(manifest: dict[str, Any]) -> tuple[dict[str, dict[str, Any]], dict[str, dict[str, Any]]]:
    kb_by_key: dict[str, dict[str, Any]] = {}
    doc_by_key: dict[str, dict[str, Any]] = {}
    for kb in manifest.get("knowledgeBases") or []:
        kb_key = kb.get("key")
        if not kb_key or kb_key in kb_by_key:
            raise DatasetError(f"知识库 key 缺失或重复: {kb_key!r}")
        kb_by_key[kb_key] = kb
        for raw_document in kb.get("documents") or []:
            doc_key = raw_document.get("key")
            if not doc_key or doc_key in doc_by_key:
                raise DatasetError(f"文档 key 缺失或重复: {doc_key!r}")
            document = dict(raw_document)
            document["knowledgeBaseKey"] = kb_key
            document["path"] = (ROOT / document.get("file", "")).resolve()
            doc_by_key[doc_key] = document
    return kb_by_key, doc_by_key


def catalog_index(
    catalog: dict[str, Any],
    doc_by_key: dict[str, dict[str, Any]],
    all_anchor_to_document: dict[str, str],
) -> dict[str, dict[str, Any]]:
    result: dict[str, dict[str, Any]] = {}
    base_entries = catalog.get("baseEntries") or []
    if len(base_entries) != 8:
        raise DatasetError(f"chunk-catalog.baseEntries 应为 8 个基础文档，实际 {len(base_entries)}")
    for group in base_entries:
        doc_key = group.get("documentKey")
        if doc_key not in doc_by_key:
            raise DatasetError(f"Chunk catalog 引用了未知基础文档: {doc_key}")
        for anchor in group.get("anchors") or []:
            if anchor not in all_anchor_to_document or all_anchor_to_document[anchor] != doc_key:
                raise DatasetError(f"基础 Chunk catalog Anchor 不属于文档: {anchor} -> {doc_key}")
            if anchor in result:
                raise DatasetError(f"Chunk catalog Anchor 重复: {anchor}")
            result[anchor] = {
                "anchor": anchor,
                "knowledgeBaseKey": group["knowledgeBaseKey"],
                "documentKey": doc_key,
                "classification": "BASELINE_GOLD",
                "interferenceType": "baseline_v1",
                "goldAnchors": [],
                "historical": False,
                "scope": "baseline_v1",
                "reviewStatus": "BASELINE_LOCKED",
            }

    document_groups = catalog.get("documents") or []
    if {item.get("documentKey") for item in document_groups} != set(doc_by_key) - {
        item.get("documentKey") for item in base_entries
    }:
        raise DatasetError("Chunk catalog 的新增文档集合与 manifest 不一致")
    for group in document_groups:
        doc_key = group.get("documentKey")
        if doc_key not in doc_by_key:
            raise DatasetError(f"Chunk catalog 引用了未知文档: {doc_key}")
        for entry in group.get("entries") or []:
            anchor = entry.get("anchor")
            if anchor in result:
                raise DatasetError(f"Chunk catalog Anchor 重复: {anchor}")
            if all_anchor_to_document.get(anchor) != doc_key:
                raise DatasetError(f"新增 Chunk catalog Anchor 不属于文档: {anchor} -> {doc_key}")
            if entry.get("classification") not in {"GOLD", "HARD_NEGATIVE", "NEUTRAL"}:
                raise DatasetError(f"Chunk catalog 分类非法: {anchor}")
            if not entry.get("interferenceType"):
                raise DatasetError(f"Chunk catalog 缺少干扰类型: {anchor}")
            result[anchor] = {
                **entry,
                "knowledgeBaseKey": group["knowledgeBaseKey"],
                "documentKey": doc_key,
                "historical": bool(group.get("historical", False)),
                "scope": group.get("scope", "unspecified"),
                "reviewStatus": group.get("reviewStatus", "PENDING_REVIEW"),
            }
            for gold_anchor in entry.get("goldAnchors") or []:
                if gold_anchor not in all_anchor_to_document:
                    raise DatasetError(f"硬负例 {anchor} 指向未知黄金证据: {gold_anchor}")
    if set(result) != set(all_anchor_to_document):
        missing = sorted(set(all_anchor_to_document) - set(result))
        extra = sorted(set(result) - set(all_anchor_to_document))
        raise DatasetError(f"Chunk catalog 覆盖不完整，缺少 {missing[:10]}，多出 {extra[:10]}")
    return result


def validate_cases(
    cases: list[dict[str, Any]],
    kb_by_key: dict[str, dict[str, Any]],
    doc_by_key: dict[str, dict[str, Any]],
    anchor_to_document: dict[str, str],
    catalog_by_anchor: dict[str, dict[str, Any]],
) -> tuple[dict[str, int], collections.Counter[str], int, int]:
    errors: list[str] = []
    expected_ids = [f"G{i:03d}" for i in range(1, 121)]
    if [item.get("id") for item in cases] != expected_ids:
        errors.append("合并后的案例 ID 必须严格为 G001..G120")
    route_counter: collections.Counter[str] = collections.Counter()
    cohort_counter: collections.Counter[str] = collections.Counter()
    question_set: set[str] = set()
    retrieval_count = 0
    cross_kb_count = 0
    evidence_cardinality: collections.Counter[str] = collections.Counter()
    for case in cases:
        case_id = case.get("id")
        question = normalize_text(case.get("question", ""))
        if not question or question in question_set:
            errors.append(f"案例 {case_id} 问题为空或重复")
        question_set.add(question)
        if len(normalize_text(case.get("expectedAnswer", ""))) < 20:
            errors.append(f"案例 {case_id} 标准答案过短")
        route = case.get("expectedRoute")
        route_counter[route] += 1
        if route not in VALID_ROUTES:
            errors.append(f"案例 {case_id} 路由非法: {route}")
        cohort = case.get("evaluationCohort")
        if cohort:
            cohort_counter[cohort] += 1
        if case.get("difficulty") not in {"简单", "中等", "困难"}:
            errors.append(f"案例 {case_id} difficulty 非法")
        if not case.get("tags"):
            errors.append(f"案例 {case_id} 缺少 tags")
        kb_keys = case.get("expectedKnowledgeBaseKeys") or []
        doc_keys = case.get("expectedDocumentKeys") or []
        anchors = case.get("evidenceAnchors") or []
        hard_negatives = case.get("hardNegativeAnchors") or []
        if set(kb_keys) - set(kb_by_key):
            errors.append(f"案例 {case_id} 引用了未知知识库: {set(kb_keys) - set(kb_by_key)}")
        if set(doc_keys) - set(doc_by_key):
            errors.append(f"案例 {case_id} 引用了未知文档: {set(doc_keys) - set(doc_by_key)}")
        if route == "LOCAL_KB":
            if not kb_keys or not doc_keys or not anchors:
                errors.append(f"LOCAL_KB 案例 {case_id} 缺少知识库、文档或证据")
            retrieval_count += 1
            if len(set(kb_keys)) > 1:
                cross_kb_count += 1
            evidence_cardinality[{1: "single", 2: "double", 3: "triple"}.get(len(anchors), "other")] += 1
            for anchor in anchors:
                if anchor_to_document.get(anchor) not in doc_keys:
                    errors.append(f"案例 {case_id} 的证据 {anchor} 不属于 expectedDocumentKeys")
                if anchor not in catalog_by_anchor:
                    errors.append(f"案例 {case_id} 的证据 {anchor} 不在 Chunk catalog")
            for doc_key in doc_keys:
                if doc_by_key[doc_key]["knowledgeBaseKey"] not in kb_keys:
                    errors.append(f"案例 {case_id} 的文档 {doc_key} 不属于 expectedKnowledgeBaseKeys")
            if len(anchors) > 3:
                errors.append(f"案例 {case_id} 证据超过 final-max-results=5 可审计的三证据上限")
            if case_id >= "G051" and not hard_negatives:
                errors.append(f"v2 检索案例 {case_id} 缺少 hardNegativeAnchors")
        elif kb_keys or doc_keys or anchors or hard_negatives:
            errors.append(f"非 LOCAL_KB 案例 {case_id} 不得携带检索真值或硬负例")
        for anchor in hard_negatives:
            metadata = catalog_by_anchor.get(anchor)
            if metadata is None:
                errors.append(f"案例 {case_id} 引用了未知硬负例: {anchor}")
            elif metadata.get("classification") != "HARD_NEGATIVE":
                errors.append(f"案例 {case_id} 的 {anchor} 不是 HARD_NEGATIVE")

        if case_id >= "G051":
            if cohort not in VALID_COHORTS:
                errors.append(f"新增案例 {case_id} evaluationCohort 非法: {cohort}")
            if case.get("calibrationSplit") not in {"DEV", "HOLDOUT"}:
                errors.append(f"新增案例 {case_id} calibrationSplit 非法")
            if not case.get("targetAdvantage"):
                errors.append(f"新增案例 {case_id} 缺少 targetAdvantage")

    expected_routes = {"LOCAL_KB": 100, "TICKET_ESCALATION": 10, "NO_ANSWER": 10}
    if dict(route_counter) != expected_routes:
        errors.append(f"路由分布错误: {dict(route_counter)}，期望 {expected_routes}")
    if errors:
        raise DatasetError("案例校验失败:\n- " + "\n- ".join(errors))
    return dict(route_counter), cohort_counter, cross_kb_count, retrieval_count


def validate_matrix(matrix: dict[str, Any], cases: list[dict[str, Any]], cross_kb_count: int) -> None:
    by_id = {case["id"]: case for case in cases}
    errors: list[str] = []
    cohorts = matrix.get("cohorts") or []
    cohort_ids: set[str] = set()
    holdout_ids: set[str] = set()
    for cohort in cohorts:
        name = cohort.get("name")
        ids = set(cohort.get("caseIds") or [])
        if len(ids) != 16:
            errors.append(f"cohort {name} 应有16条案例")
        if cohort_ids & ids:
            errors.append(f"cohort 案例重叠: {sorted(cohort_ids & ids)}")
        cohort_ids.update(ids)
        declared_holdout = set(cohort.get("holdoutCaseIds") or [])
        holdout_ids.update(declared_holdout)
        for case_id in ids:
            case = by_id.get(case_id)
            if case is None:
                errors.append(f"challenge matrix 引用未知案例: {case_id}")
            elif case.get("evaluationCohort") != name:
                errors.append(f"案例 {case_id} 的 cohort 与 matrix 不一致")
        for case_id in declared_holdout:
            if by_id.get(case_id, {}).get("calibrationSplit") != "HOLDOUT":
                errors.append(f"matrix holdout {case_id} 未标记 HOLDOUT")
    if cohort_ids != {f"G{i:03d}" for i in range(51, 115)}:
        errors.append("四个检索 cohort 必须恰好覆盖 G051..G114")
    if holdout_ids != {"G063", "G064", "G065", "G066", "G079", "G080", "G081", "G082", "G095", "G096", "G097", "G111", "G112", "G113"}:
        errors.append("HOLDOUT 案例集合与冻结规划不一致")
    if matrix.get("crossKnowledgeBaseCaseCount") != cross_kb_count:
        errors.append("challenge matrix 的跨知识库数量与案例实际数量不一致")
    if matrix.get("evidenceCardinality") != {"single": 24, "double": 32, "triple": 8}:
        errors.append("challenge matrix 的证据基数规划不符合 24/32/8")
    if errors:
        raise DatasetError("challenge matrix 校验失败:\n- " + "\n- ".join(errors))


def validate_bundle() -> dict[str, Any]:
    manifest = load_json(MANIFEST_PATH)
    additions = load_json(CASES_PATH)
    catalog = load_json(CATALOG_PATH)
    matrix = load_json(MATRIX_PATH)
    base_cases = load_base_cases(manifest)
    cases: list[dict[str, Any]] = []
    for base_case in base_cases:
        cases.append({
            **base_case,
            "evaluationCohort": "BASELINE_REGRESSION",
            "hardNegativeAnchors": [],
            "targetAdvantage": "BASELINE",
            "calibrationSplit": "BASELINE",
        })
    cases.extend(additions)
    if len(additions) != 70:
        raise DatasetError(f"v2 cases.json 应有70条新增案例，实际 {len(additions)}")
    if (manifest.get("dataset") or {}).get("expectedCaseCount") != 120:
        raise DatasetError("manifest.dataset.expectedCaseCount 必须为120")

    kb_by_key, doc_by_key = document_index(manifest)
    anchor_to_document: dict[str, str] = {}
    document_hashes: dict[str, str] = {}
    document_chunk_counts: dict[str, int] = {}
    for doc_key, document in doc_by_key.items():
        path = document["path"]
        if not path.is_file():
            raise DatasetError(f"文档文件不存在: {path}")
        _, anchors = read_document(path)
        for anchor in anchors:
            if anchor in anchor_to_document:
                raise DatasetError(f"全局证据编号重复: {anchor}")
            anchor_to_document[anchor] = doc_key
        document_hashes[doc_key] = sha256(path)
        document_chunk_counts[doc_key] = len(anchors)

    catalog_by_anchor = catalog_index(catalog, doc_by_key, anchor_to_document)
    route_counts, cohort_counts, cross_kb_count, retrieval_count = validate_cases(
        cases, kb_by_key, doc_by_key, anchor_to_document, catalog_by_anchor
    )
    validate_matrix(matrix, cases, cross_kb_count)

    dataset_spec = manifest.get("dataset") or {}
    if len(kb_by_key) != 2 or len(doc_by_key) != 24:
        raise DatasetError(f"知识库/文档数量应为2/24，实际为{len(kb_by_key)}/{len(doc_by_key)}")
    if sum(document_chunk_counts.values()) != dataset_spec.get("expectedChunkCount"):
        raise DatasetError(
            f"Chunk 数量应为 {dataset_spec.get('expectedChunkCount')}，实际 {sum(document_chunk_counts.values())}"
        )
    if sum(document_chunk_counts.values()) != 284 or sum(
        count for key, count in document_chunk_counts.items() if key not in {
            "enterprise-work-attendance", "enterprise-leave-travel", "enterprise-expense-procurement",
            "enterprise-security-compliance", "it-identity-access", "it-network-device",
            "it-collaboration-software", "it-service-management",
        }
    ) != 232:
        raise DatasetError("v2 新增语料应为232个Chunk，总量应为284")
    if retrieval_count != 100 or cross_kb_count != 24:
        raise DatasetError(f"检索/跨库案例数量应为100/24，实际为{retrieval_count}/{cross_kb_count}")
    if cohort_counts.get("VECTOR_SEMANTIC") != 16 or cohort_counts.get("BM25_LEXICAL") != 16 or cohort_counts.get("HYBRID_COMPLEMENTARY") != 16 or cohort_counts.get("RERANK_HARD_NEGATIVE") != 16:
        raise DatasetError(f"四个检索 cohort 必须各16条，实际为 {dict(cohort_counts)}")

    return {
        "manifest": manifest,
        "cases": cases,
        "knowledgeBases": kb_by_key,
        "documents": doc_by_key,
        "anchorToDocument": anchor_to_document,
        "documentHashes": document_hashes,
        "routeCounts": route_counts,
        "scenarioCounts": dict(collections.Counter(case.get("scenarioType") for case in cases)),
        "usedAnchorCount": len(anchor_to_document),
        "catalog": catalog,
        "matrix": matrix,
        "cohortCounts": dict(cohort_counts),
        "documentChunkCounts": document_chunk_counts,
    }


def load_v1_importer() -> Any:
    importer_path = BASE_ROOT / "dataset_tool.py"
    spec = importlib.util.spec_from_file_location("golden_dataset_v1_importer", importer_path)
    if spec is None or spec.loader is None:
        raise DatasetError(f"无法加载 v1 导入工具: {importer_path}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    module.ROOT = ROOT
    module.MANIFEST_PATH = MANIFEST_PATH
    module.CASES_PATH = CASES_PATH
    return module


def apply_bundle(args: argparse.Namespace, bundle: dict[str, Any]) -> None:
    if not args.token:
        raise DatasetError("缺少管理员 token，请传 --token 或设置 RAG_EVAL_ADMIN_TOKEN")
    importer = load_v1_importer()
    importer.apply_bundle(args, bundle)
    output = Path(args.output)
    if not output.is_absolute():
        output = ROOT / output
    snapshot = load_json(output)
    snapshot["baseDataset"] = bundle["manifest"]["baseDataset"]
    snapshot["baseCasesSha256"] = sha256(BASE_CASES_PATH)
    snapshot["catalogSha256"] = sha256(CATALOG_PATH)
    snapshot["matrixSha256"] = sha256(MATRIX_PATH)
    snapshot["caseCount"] = len(bundle["cases"])
    snapshot["chunkCount"] = bundle["usedAnchorCount"]
    output.write_text(json.dumps(snapshot, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"v2 导入审计字段已补充：{len(bundle['cases'])} 条案例，{bundle['usedAnchorCount']} 个 Chunk")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command", required=True)
    subparsers.add_parser("validate", help="仅执行离线质量与一致性校验")
    apply_parser = subparsers.add_parser("apply", help="导入v1回归层+v2挑战层共120条案例")
    apply_parser.add_argument("--base-url", default=os.getenv("RAG_EVAL_BACKEND_URL", "http://localhost:8080"))
    apply_parser.add_argument("--token", default=os.getenv("RAG_EVAL_ADMIN_TOKEN", ""))
    apply_parser.add_argument("--request-timeout", type=float, default=60.0)
    apply_parser.add_argument("--ingest-timeout", type=float, default=1800.0)
    apply_parser.add_argument("--poll-interval", type=float, default=2.0)
    apply_parser.add_argument("--output", default="resolved-dataset-v2.json")
    return parser


def main() -> int:
    args = build_parser().parse_args()
    try:
        bundle = validate_bundle()
        print(
            "离线校验通过："
            f"{len(bundle['cases'])} 条案例，"
            f"路由分布 {bundle['routeCounts']}，"
            f"cohort 分布 {bundle['cohortCounts']}，"
            f"{bundle['usedAnchorCount']} 个 Chunk。"
        )
        if args.command == "apply":
            apply_bundle(args, bundle)
        return 0
    except DatasetError as exc:
        print(str(exc), file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
