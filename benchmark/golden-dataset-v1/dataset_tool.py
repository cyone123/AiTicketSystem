#!/usr/bin/env python3
"""Validate and import the enterprise-policy/IT golden evaluation dataset."""

from __future__ import annotations

import argparse
import collections
import hashlib
import json
import os
import re
import sys
import time
from pathlib import Path
from typing import Any


ROOT = Path(__file__).resolve().parent
MANIFEST_PATH = ROOT / "manifest.json"
CASES_PATH = ROOT / "cases.json"
ROUTE_COUNTS = {
    "LOCAL_KB": 36,
    "TICKET_ESCALATION": 7,
    "NO_ANSWER": 7,
}
VALID_ROUTES = set(ROUTE_COUNTS)
ANCHOR_PATTERN = re.compile(r"\[([A-Z]+(?:-[A-Z]+)*-\d{2})\]")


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
    return digest.hexdigest()


def normalize_text(value: str) -> str:
    return re.sub(r"\s+", " ", value or "").strip()


def validate_bundle() -> dict[str, Any]:
    manifest = load_json(MANIFEST_PATH)
    cases = load_json(CASES_PATH)
    errors: list[str] = []

    dataset = manifest.get("dataset") or {}
    knowledge_bases = manifest.get("knowledgeBases") or []
    if dataset.get("expectedCaseCount") != 50:
        errors.append("manifest.dataset.expectedCaseCount 必须为 50")
    if len(cases) != dataset.get("expectedCaseCount"):
        errors.append(f"案例数量为 {len(cases)}，与 expectedCaseCount 不一致")

    kb_by_key: dict[str, dict[str, Any]] = {}
    doc_by_key: dict[str, dict[str, Any]] = {}
    anchor_to_doc: dict[str, str] = {}
    document_hashes: dict[str, str] = {}
    for kb in knowledge_bases:
        kb_key = kb.get("key")
        if not kb_key or kb_key in kb_by_key:
            errors.append(f"知识库 key 缺失或重复: {kb_key!r}")
            continue
        kb_by_key[kb_key] = kb
        if not normalize_text(kb.get("name", "")) or not normalize_text(kb.get("description", "")):
            errors.append(f"知识库 {kb_key} 缺少名称或描述")
        for document in kb.get("documents") or []:
            doc_key = document.get("key")
            if not doc_key or doc_key in doc_by_key:
                errors.append(f"文档 key 缺失或重复: {doc_key!r}")
                continue
            source_path = ROOT / document.get("file", "")
            if not source_path.is_file():
                errors.append(f"文档文件不存在: {source_path}")
                continue
            document = dict(document)
            document["knowledgeBaseKey"] = kb_key
            document["path"] = source_path
            doc_by_key[doc_key] = document
            document_hashes[doc_key] = sha256(source_path)

            text = source_path.read_text(encoding="utf-8")
            paragraphs = [normalize_text(item) for item in text.split("\n\n") if normalize_text(item)]
            if not paragraphs:
                errors.append(f"文档 {doc_key} 没有有效段落")
            for paragraph_index, paragraph in enumerate(paragraphs):
                if not 50 <= len(paragraph) <= 100:
                    errors.append(
                        f"文档 {doc_key} 的段落长度 {len(paragraph)} 不在 TXT 单 Chunk 安全区间 50..100"
                    )
                if (
                    paragraph_index > 0
                    and len(paragraphs[paragraph_index - 1]) + len(paragraph) <= 100
                ):
                    errors.append(
                        f"文档 {doc_key} 的相邻证据段会被合并为同一 Chunk: "
                        f"{paragraph_index}/{paragraph_index + 1}"
                    )
                anchors = ANCHOR_PATTERN.findall(paragraph)
                if len(anchors) != 1 or not paragraph.startswith(f"[{anchors[0]}]"):
                    errors.append(f"文档 {doc_key} 存在无效证据段落: {paragraph[:40]}")
                    continue
                anchor = anchors[0]
                if anchor in anchor_to_doc:
                    errors.append(f"证据编号重复: {anchor}")
                anchor_to_doc[anchor] = doc_key

    ids: set[str] = set()
    questions: set[str] = set()
    route_counter: collections.Counter[str] = collections.Counter()
    scenario_counter: collections.Counter[str] = collections.Counter()
    used_anchors: set[str] = set()
    for index, case in enumerate(cases, start=1):
        case_id = case.get("id")
        expected_id = f"G{index:03d}"
        if case_id != expected_id:
            errors.append(f"第 {index} 条案例 ID 应为 {expected_id}，实际为 {case_id!r}")
        if case_id in ids:
            errors.append(f"案例 ID 重复: {case_id}")
        ids.add(case_id)

        question = normalize_text(case.get("question", ""))
        answer = normalize_text(case.get("expectedAnswer", ""))
        if not question or question in questions:
            errors.append(f"案例 {case_id} 问题为空或重复")
        questions.add(question)
        if len(answer) < 20:
            errors.append(f"案例 {case_id} 标准答案过短")

        route = case.get("expectedRoute")
        route_counter[route] += 1
        scenario_counter[case.get("scenarioType")] += 1
        if route not in VALID_ROUTES:
            errors.append(f"案例 {case_id} 路由非法: {route!r}")

        kb_keys = case.get("expectedKnowledgeBaseKeys") or []
        doc_keys = case.get("expectedDocumentKeys") or []
        anchors = case.get("evidenceAnchors") or []
        unknown_kbs = set(kb_keys) - set(kb_by_key)
        unknown_docs = set(doc_keys) - set(doc_by_key)
        if unknown_kbs:
            errors.append(f"案例 {case_id} 引用了未知知识库: {sorted(unknown_kbs)}")
        if unknown_docs:
            errors.append(f"案例 {case_id} 引用了未知文档: {sorted(unknown_docs)}")

        if route == "LOCAL_KB":
            if not kb_keys or not doc_keys or not anchors:
                errors.append(f"LOCAL_KB 案例 {case_id} 缺少知识库、文档或证据")
            for anchor in anchors:
                owner_doc = anchor_to_doc.get(anchor)
                if owner_doc is None:
                    errors.append(f"案例 {case_id} 引用了未知证据: {anchor}")
                elif owner_doc not in doc_keys:
                    errors.append(f"案例 {case_id} 的证据 {anchor} 不属于 expectedDocumentKeys")
                used_anchors.add(anchor)
            for doc_key in doc_keys:
                document = doc_by_key.get(doc_key)
                if document and document["knowledgeBaseKey"] not in kb_keys:
                    errors.append(f"案例 {case_id} 的文档 {doc_key} 不属于期望知识库")
            if case.get("scenarioType") == "multi-kb" and len(set(kb_keys)) < 2:
                errors.append(f"多知识库案例 {case_id} 至少需要两个期望知识库")
        elif kb_keys or doc_keys or anchors:
            errors.append(f"非 LOCAL_KB 案例 {case_id} 的知识库、文档和证据必须为空")

        if not normalize_text(case.get("category", "")):
            errors.append(f"案例 {case_id} 缺少 category")
        if case.get("difficulty") not in {"简单", "中等", "困难"}:
            errors.append(f"案例 {case_id} difficulty 非法")
        if not case.get("tags"):
            errors.append(f"案例 {case_id} 缺少 tags")

    if dict(route_counter) != ROUTE_COUNTS:
        errors.append(f"路由分布错误: {dict(route_counter)}，期望 {ROUTE_COUNTS}")
    if scenario_counter.get("multi-kb") != 6:
        errors.append("multi-kb 案例必须为 6 条")
    if len(knowledge_bases) != 2 or len(doc_by_key) != 8:
        errors.append(f"知识库/文档数量应为 2/8，实际为 {len(knowledge_bases)}/{len(doc_by_key)}")

    if errors:
        raise DatasetError("黄金集校验失败:\n- " + "\n- ".join(errors))

    return {
        "manifest": manifest,
        "cases": cases,
        "knowledgeBases": kb_by_key,
        "documents": doc_by_key,
        "anchorToDocument": anchor_to_doc,
        "documentHashes": document_hashes,
        "routeCounts": dict(route_counter),
        "scenarioCounts": dict(scenario_counter),
        "usedAnchorCount": len(used_anchors),
    }


class ApiClient:
    def __init__(self, base_url: str, token: str, request_timeout: float):
        try:
            import requests
        except ImportError as exc:
            raise DatasetError("apply 命令需要 requests：pip install requests") from exc
        self.requests = requests
        self.base_url = base_url.rstrip("/")
        self.timeout = request_timeout
        self.session = requests.Session()
        self.session.headers.update({"Authorization": token})

    def call(self, method: str, path: str, **kwargs: Any) -> Any:
        response = self.session.request(
            method,
            f"{self.base_url}/{path.lstrip('/')}",
            timeout=self.timeout,
            **kwargs,
        )
        try:
            body = response.json()
        except ValueError as exc:
            raise DatasetError(
                f"{method} {path} 返回非 JSON（HTTP {response.status_code}）: {response.text[:200]}"
            ) from exc
        if not response.ok or body.get("code") != 1:
            raise DatasetError(
                f"{method} {path} 失败（HTTP {response.status_code}）: "
                f"{body.get('message') or response.text[:200]}"
            )
        return body.get("data")


def ensure_knowledge_bases(api: ApiClient, bundle: dict[str, Any]) -> dict[str, int]:
    existing = {item["name"]: item for item in (api.call("GET", "/knowledge-base") or [])}
    resolved: dict[str, int] = {}
    for kb in bundle["manifest"]["knowledgeBases"]:
        current = existing.get(kb["name"])
        payload = {"name": kb["name"], "description": kb["description"]}
        if current is None:
            current = api.call("POST", "/knowledge-base", json=payload)
            print(f"创建知识库: {kb['name']} -> {current['id']}")
        elif current.get("description") != kb["description"]:
            current = api.call("PUT", f"/knowledge-base/{current['id']}", json=payload)
            print(f"更新知识库描述: {kb['name']}")
        if current.get("status") != 1:
            current = api.call(
                "PUT",
                f"/knowledge-base/{current['id']}/status",
                json={"status": 1},
            )
            print(f"启用知识库: {kb['name']}")
        resolved[kb["key"]] = int(current["id"])
    return resolved


def list_eval_documents(api: ApiClient) -> list[dict[str, Any]]:
    return api.call("GET", "/rag-evaluation/documents") or []


def wait_for_ingestion(
    api: ApiClient,
    job_id: int,
    document_title: str,
    deadline: float,
    poll_interval: float,
) -> None:
    while time.monotonic() < deadline:
        job = api.call("GET", "/document/ingest/job", params={"jobId": job_id})
        status = job.get("status")
        if status == "SUCCEEDED":
            print(f"文档入库完成: {document_title}")
            return
        if status == "FAILED":
            raise DatasetError(f"文档 {document_title} 入库失败: {job.get('errorMessage')}")
        time.sleep(poll_interval)
    raise DatasetError(f"等待文档 {document_title} 入库超时")


def ensure_documents(
    api: ApiClient,
    bundle: dict[str, Any],
    kb_ids: dict[str, int],
    ingest_timeout: float,
    poll_interval: float,
) -> dict[str, int]:
    existing = {
        (int(item["knowledgeBaseId"]), item["title"]): item
        for item in list_eval_documents(api)
    }
    resolved: dict[str, int] = {}
    pending: list[tuple[int, int, str]] = []
    for doc_key, document in bundle["documents"].items():
        kb_id = kb_ids[document["knowledgeBaseKey"]]
        current = existing.get((kb_id, document["title"]))
        if current is None:
            with document["path"].open("rb") as stream:
                uploaded = api.call(
                    "POST",
                    "/document/upload",
                    params={"knowledgeBaseId": kb_id},
                    files={"file": (document["title"], stream, "text/plain; charset=utf-8")},
                )
            current = {
                "id": uploaded["id"],
                "title": uploaded["title"],
                "knowledgeBaseId": uploaded["knowledgeBaseId"],
                "ready": False,
            }
            print(f"上传文档: {document['title']} -> {uploaded['id']}")
        document_id = int(current["id"])
        resolved[doc_key] = document_id
        if not current.get("ready"):
            job = api.call("GET", "/document/ingest", params={"documentId": document_id})
            pending.append((int(job["id"]), document_id, document["title"]))
            print(f"提交入库: {document['title']} -> job {job['id']}")

    deadline = time.monotonic() + ingest_timeout
    for job_id, _, title in pending:
        wait_for_ingestion(api, job_id, title, deadline, poll_interval)

    refreshed = {
        (int(item["knowledgeBaseId"]), item["title"]): item
        for item in list_eval_documents(api)
    }
    for doc_key, document in bundle["documents"].items():
        kb_id = kb_ids[document["knowledgeBaseKey"]]
        current = refreshed.get((kb_id, document["title"]))
        if current is None or not current.get("ready"):
            raise DatasetError(f"文档未进入 ready 状态: {document['title']}")
        resolved[doc_key] = int(current["id"])
    return resolved


def resolve_chunks(
    api: ApiClient,
    bundle: dict[str, Any],
    document_ids: dict[str, int],
) -> dict[str, str]:
    resolved: dict[str, str] = {}
    for doc_key, document_id in document_ids.items():
        chunks = api.call("GET", f"/rag-evaluation/documents/{document_id}/chunks") or []
        for anchor, owner_doc in bundle["anchorToDocument"].items():
            if owner_doc != doc_key:
                continue
            matches = [
                item["chunkId"]
                for item in chunks
                if f"[{anchor}]" in normalize_text(item.get("textPreview", ""))
            ]
            if len(matches) != 1:
                raise DatasetError(
                    f"证据 {anchor} 在文档 {doc_key} 中匹配到 {len(matches)} 个 Chunk；"
                    "请确认 Elasticsearch 已启用且 TXT 切片策略未变化"
                )
            resolved[anchor] = matches[0]
    return resolved


def ensure_dataset(api: ApiClient, bundle: dict[str, Any]) -> int:
    spec = bundle["manifest"]["dataset"]
    page = api.call(
        "POST",
        "/rag-evaluation/datasets/page",
        json={"currentPage": 1, "pageSize": 1000},
    )
    matches = [
        item
        for item in (page.get("results") or [])
        if item.get("name") == spec["name"] and item.get("version") == spec["version"]
    ]
    payload = {
        "name": spec["name"],
        "description": spec["description"],
        "version": spec["version"],
        "status": "ACTIVE",
    }
    if matches:
        current = matches[0]
        if current.get("description") != spec["description"] or current.get("status") != "ACTIVE":
            payload["id"] = current["id"]
            current = api.call("PUT", "/rag-evaluation/datasets", json=payload)
        print(f"复用评估数据集: {spec['name']} -> {current['id']}")
        return int(current["id"])
    created = api.call("POST", "/rag-evaluation/datasets", json=payload)
    print(f"创建评估数据集: {spec['name']} -> {created['id']}")
    return int(created["id"])


def existing_cases_by_gold_id(api: ApiClient, dataset_id: int) -> dict[str, dict[str, Any]]:
    rows = fetch_dataset_cases(api, dataset_id)
    result: dict[str, dict[str, Any]] = {}
    for item in rows:
        tags = {tag.strip() for tag in (item.get("tags") or "").split(",")}
        for tag in tags:
            if re.fullmatch(r"G\d{3}", tag):
                result[tag] = item
    return result


def fetch_dataset_cases(api: ApiClient, dataset_id: int) -> list[dict[str, Any]]:
    page = api.call(
        "POST",
        "/rag-evaluation/cases/page",
        json={"datasetId": dataset_id, "currentPage": 1, "pageSize": 1000},
    )
    return page.get("results") or []


def verify_ready_case_set(api: ApiClient, dataset_id: int, expected_ids: set[str]) -> None:
    active_ids: set[str] = set()
    untagged_active: list[Any] = []
    for item in fetch_dataset_cases(api, dataset_id):
        if not item.get("enabled") or item.get("reviewStatus") != "READY":
            continue
        tags = {tag.strip() for tag in (item.get("tags") or "").split(",")}
        gold_ids = {tag for tag in tags if re.fullmatch(r"G\d{3}", tag)}
        if not gold_ids:
            untagged_active.append(item.get("id"))
        active_ids.update(gold_ids)
    if untagged_active:
        raise DatasetError(
            "目标数据集存在未带 Gxxx 标签的 READY 启用案例，会污染50条基线: "
            f"{untagged_active}"
        )
    if active_ids != expected_ids:
        raise DatasetError(
            f"导入后 READY 案例集合不一致，缺少 {sorted(expected_ids - active_ids)}，"
            f"多出 {sorted(active_ids - expected_ids)}"
        )


def publish_cases(
    api: ApiClient,
    bundle: dict[str, Any],
    dataset_id: int,
    kb_ids: dict[str, int],
    document_ids: dict[str, int],
    chunk_ids: dict[str, str],
) -> list[dict[str, Any]]:
    existing = existing_cases_by_gold_id(api, dataset_id)
    published: list[dict[str, Any]] = []
    for case in bundle["cases"]:
        payload = {
            "datasetId": dataset_id,
            "question": case["question"],
            "expectedAnswer": case["expectedAnswer"],
            "expectedRoute": case["expectedRoute"],
            "expectedKnowledgeBaseIds": json.dumps(
                [kb_ids[key] for key in case["expectedKnowledgeBaseKeys"]],
                ensure_ascii=False,
                separators=(",", ":"),
            ),
            "expectedSourceDocIds": json.dumps(
                [document_ids[key] for key in case["expectedDocumentKeys"]],
                ensure_ascii=False,
                separators=(",", ":"),
            ),
            "expectedChunkIds": json.dumps(
                [chunk_ids[key] for key in case["evidenceAnchors"]],
                ensure_ascii=False,
                separators=(",", ":"),
            ),
            "category": case["category"],
            "difficulty": case["difficulty"],
            "tags": ",".join([case["id"], case["scenarioType"], *case["tags"]]),
            "enabled": True,
            "reviewStatus": "READY",
        }
        current = existing.get(case["id"])
        if current:
            payload["id"] = current["id"]
        saved = api.call("POST", "/rag-evaluation/cases", json=payload)
        published.append({"goldId": case["id"], "databaseId": saved["id"], **payload})
        print(f"{'更新' if current else '创建'}案例: {case['id']} -> {saved['id']}")
    return published


def apply_bundle(args: argparse.Namespace, bundle: dict[str, Any]) -> None:
    if not args.token:
        raise DatasetError("缺少管理员 token，请传 --token 或设置 RAG_EVAL_ADMIN_TOKEN")
    api = ApiClient(args.base_url, args.token, args.request_timeout)
    kb_ids = ensure_knowledge_bases(api, bundle)
    document_ids = ensure_documents(
        api,
        bundle,
        kb_ids,
        args.ingest_timeout,
        args.poll_interval,
    )
    chunk_ids = resolve_chunks(api, bundle, document_ids)
    dataset_id = ensure_dataset(api, bundle)
    published = publish_cases(api, bundle, dataset_id, kb_ids, document_ids, chunk_ids)
    verify_ready_case_set(api, dataset_id, {case["id"] for case in bundle["cases"]})

    snapshot = {
        "datasetId": dataset_id,
        "datasetName": bundle["manifest"]["dataset"]["name"],
        "datasetVersion": bundle["manifest"]["dataset"]["version"],
        "manifestSha256": sha256(MANIFEST_PATH),
        "casesSha256": sha256(CASES_PATH),
        "documentSha256": bundle["documentHashes"],
        "knowledgeBaseIds": kb_ids,
        "documentIds": document_ids,
        "chunkIdsByEvidenceAnchor": chunk_ids,
        "cases": published,
    }
    output = Path(args.output)
    if not output.is_absolute():
        output = ROOT / output
    output.write_text(
        json.dumps(snapshot, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    print(f"导入完成：{len(published)} 条 READY 案例，解析 {len(chunk_ids)} 个证据 Chunk")
    print(f"解析快照：{output}")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="command", required=True)
    subparsers.add_parser("validate", help="仅执行离线质量与一致性校验")
    apply_parser = subparsers.add_parser("apply", help="创建知识库、入库语料并写入50条黄金案例")
    apply_parser.add_argument(
        "--base-url",
        default=os.getenv("RAG_EVAL_BACKEND_URL", "http://localhost:8080"),
        help="后端地址；直连默认不带 /api，经前端代理时可显式添加 /api",
    )
    apply_parser.add_argument("--token", default=os.getenv("RAG_EVAL_ADMIN_TOKEN", ""))
    apply_parser.add_argument("--request-timeout", type=float, default=60.0)
    apply_parser.add_argument("--ingest-timeout", type=float, default=900.0)
    apply_parser.add_argument("--poll-interval", type=float, default=2.0)
    apply_parser.add_argument("--output", default="resolved-dataset.json")
    return parser


def main() -> int:
    args = build_parser().parse_args()
    try:
        bundle = validate_bundle()
        print(
            "离线校验通过："
            f"{len(bundle['cases'])} 条案例，"
            f"路由分布 {bundle['routeCounts']}，"
            f"场景分布 {bundle['scenarioCounts']}，"
            f"{bundle['usedAnchorCount']} 个被引用证据。"
        )
        if args.command == "apply":
            apply_bundle(args, bundle)
        return 0
    except DatasetError as exc:
        print(str(exc), file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
