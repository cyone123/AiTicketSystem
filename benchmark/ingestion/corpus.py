from __future__ import annotations

import argparse
import hashlib
import io
import json
import random
import zipfile
from collections.abc import Mapping, Sequence
from pathlib import Path
from typing import Any

from benchmark.common.artifacts import write_json_atomic

from .models import CorpusFile, CorpusManifest

GENERATOR_VERSION = "1.0.1"
SCHEMA_VERSION = "1.0"
DEFAULT_CORPUS_ROOT = Path(__file__).with_name("corpus")
CORPUS_SPECS = {
    "ingest-medium-24": {"purpose": "multi-document throughput and concurrency", "documents": 24, "sections": 200},
    "ingest-large-1": {"purpose": "single-large-document in-flight tuning", "documents": 1, "sections": 2400},
    "ingest-real-8": {"purpose": "real-provider confirmation", "documents": 8, "sections": 90},
}
_WORDS = ["access", "approval", "workflow", "incident", "service", "account", "endpoint", "policy", "audit", "recovery", "network", "device", "employee", "ticket", "knowledge", "document", "security", "change", "request", "platform", "capacity", "owner", "verification", "escalation", "retention", "backup", "compliance", "availability"]


class CorpusError(ValueError):
    pass


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def _section(seed: int, document_number: int, section_number: int) -> str:
    local = random.Random(f"{seed}:{document_number}:{section_number}:{GENERATOR_VERSION}")
    words = [local.choice(_WORDS) for _ in range(4)]
    identity = f"DOC-{document_number:03d}-SEC-{section_number:05d}-SEED-{seed}"
    signature = hashlib.sha256(f"{identity}:{' '.join(words)}".encode()).hexdigest()[:8]
    # TXT chunks are 100 characters today. Keeping each unique paragraph near 70-90
    # characters makes the declared section count a useful calibration target without
    # baking an estimated chunk count into the manifest.
    return f"[{identity}-{signature}] {' '.join(words)}."


def _write_atomic(path: Path, content: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_suffix(path.suffix + ".tmp")
    temporary.write_bytes(content)
    temporary.replace(path)


def _manifest_from_payload(payload: Mapping[str, Any]) -> CorpusManifest:
    try:
        files = tuple(CorpusFile(
            name=str(item["name"]), byte_size=int(item["byteSize"]), sha256=str(item["sha256"]),
            expected_chunk_count=(None if item.get("expectedChunkCount") is None else int(item["expectedChunkCount"])),
        ) for item in payload["files"])
        return CorpusManifest(
            schema_version=str(payload["schemaVersion"]), generator_version=str(payload["generatorVersion"]),
            name=str(payload["name"]), purpose=str(payload["purpose"]), seed=int(payload["seed"]),
            files=files, expected_total_chunks=(None if payload.get("expectedTotalChunks") is None
                                                else int(payload["expectedTotalChunks"])),
        )
    except (KeyError, TypeError, ValueError) as exc:
        raise CorpusError(f"invalid corpus manifest: {exc}") from exc


def load_manifest(path: Path) -> CorpusManifest:
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise CorpusError(f"cannot read corpus manifest {path}: {exc}") from exc
    if not isinstance(payload, dict):
        raise CorpusError("corpus manifest root must be an object")
    return _manifest_from_payload(payload)


def generate_text_corpus(name: str, output_root: Path = DEFAULT_CORPUS_ROOT, seed: int = 20260728) -> Path:
    if name not in CORPUS_SPECS:
        raise CorpusError(f"unknown corpus {name!r}; expected one of {', '.join(sorted(CORPUS_SPECS))}")
    spec = CORPUS_SPECS[name]
    corpus_dir = output_root / name
    corpus_dir.mkdir(parents=True, exist_ok=True)
    files: list[CorpusFile] = []
    for document_number in range(1, int(spec["documents"]) + 1):
        file_name = f"{name}-{document_number:03d}.txt"
        path = corpus_dir / file_name
        header = (
            f"Synthetic ingestion benchmark document {document_number:03d}\n"
            f"generator={GENERATOR_VERSION}; seed={seed}; corpus={name}\n\n"
        )
        body = "\n\n".join(
            _section(seed, document_number, section_number)
            for section_number in range(1, int(spec["sections"]) + 1)
        ) + "\n"
        _write_atomic(path, (header + body).encode("utf-8"))
        files.append(CorpusFile(file_name, path.stat().st_size, sha256(path)))
    manifest = CorpusManifest(
        schema_version=SCHEMA_VERSION, generator_version=GENERATOR_VERSION,
        name=name, purpose=str(spec["purpose"]), seed=seed, files=tuple(files),
    )
    manifest_path = corpus_dir / "manifest.json"
    write_json_atomic(manifest_path, manifest.to_dict())
    return manifest_path


def verify_corpus(manifest_path: Path) -> CorpusManifest:
    manifest = load_manifest(manifest_path)
    actual_names = {path.name for path in manifest_path.parent.iterdir() if path.is_file() and path.name != "manifest.json"}
    expected_names = {item.name for item in manifest.files}
    allowed_extra = {"PROVENANCE.md"} if manifest.name == "ingest-format-smoke" else set()
    if actual_names != expected_names | allowed_extra:
        raise CorpusError(
            f"corpus file set mismatch; missing={sorted(expected_names - actual_names)}, "
            f"extra={sorted(actual_names - expected_names - allowed_extra)}"
        )
    seen_content: set[str] = set()
    for item in manifest.files:
        path = manifest_path.parent / item.name
        if path.stat().st_size != item.byte_size:
            raise CorpusError(f"byte-size mismatch: {item.name}")
        actual = sha256(path)
        if actual != item.sha256:
            raise CorpusError(f"SHA-256 mismatch: {item.name}")
        if actual in seen_content:
            raise CorpusError(f"duplicate document content: {item.name}")
        seen_content.add(actual)
    return manifest


def freeze_chunk_counts(manifest_path: Path, counts: Mapping[str, int]) -> CorpusManifest:
    manifest = verify_corpus(manifest_path)
    expected_names = {item.name for item in manifest.files}
    if set(counts) != expected_names:
        missing = sorted(expected_names - set(counts))
        extra = sorted(set(counts) - expected_names)
        raise CorpusError(f"calibration file set mismatch; missing={missing}, extra={extra}")
    normalized: dict[str, int] = {}
    for name, value in counts.items():
        if isinstance(value, bool) or not isinstance(value, int) or value <= 0:
            raise CorpusError(f"calibrated chunk count for {name} must be a positive integer")
        normalized[name] = value
    frozen = CorpusManifest(
        schema_version=manifest.schema_version, generator_version=manifest.generator_version,
        name=manifest.name, purpose=manifest.purpose, seed=manifest.seed,
        files=tuple(CorpusFile(item.name, item.byte_size, item.sha256, normalized[item.name])
                    for item in manifest.files),
        expected_total_chunks=sum(normalized.values()),
    )
    write_json_atomic(manifest_path, frozen.to_dict())
    return frozen


def _pdf_bytes(text: str) -> bytes:
    safe = text.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
    stream = f"BT /F1 12 Tf 72 720 Td ({safe}) Tj ET".encode("ascii")
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        b"<< /Length " + str(len(stream)).encode("ascii") + b" >>\nstream\n" + stream + b"\nendstream",
    ]
    output = io.BytesIO()
    output.write(b"%PDF-1.4\n")
    offsets = [0]
    for index, obj in enumerate(objects, 1):
        offsets.append(output.tell())
        output.write(f"{index} 0 obj\n".encode("ascii") + obj + b"\nendobj\n")
    xref = output.tell()
    output.write(f"xref\n0 {len(objects)+1}\n".encode("ascii"))
    output.write(b"0000000000 65535 f \n")
    for offset in offsets[1:]:
        output.write(f"{offset:010d} 00000 n \n".encode("ascii"))
    output.write(f"trailer << /Size {len(objects)+1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode("ascii"))
    return output.getvalue()


def _docx_bytes(text: str) -> bytes:
    escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    entries = {
        "[Content_Types].xml": '<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>',
        "_rels/.rels": '<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>',
        "word/document.xml": f'<?xml version="1.0"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>{escaped}</w:t></w:r></w:p></w:body></w:document>',
    }
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name, content in entries.items():
            info = zipfile.ZipInfo(name, date_time=(2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o600 << 16
            archive.writestr(info, content.encode("utf-8"))
    return output.getvalue()


def generate_format_smoke(output_root: Path = DEFAULT_CORPUS_ROOT, seed: int = 20260728) -> Path:
    directory = output_root / "ingest-format-smoke"
    directory.mkdir(parents=True, exist_ok=True)
    identity = f"FORMAT-SMOKE-SEED-{seed}"
    payloads = {
        "format-smoke.txt": f"{identity}-TXT deterministic parser fixture.\n".encode(),
        "format-smoke.md": f"# Parser fixture\n\n{identity}-MARKDOWN deterministic parser fixture.\n".encode(),
        "format-smoke.pdf": _pdf_bytes(f"{identity}-PDF deterministic parser fixture."),
        "format-smoke.docx": _docx_bytes(f"{identity}-DOCX deterministic parser fixture."),
        "PROVENANCE.md": (
            "# Fixture provenance\n\nAll four fixtures are generated locally by "
            f"`benchmark.ingestion.corpus` version {GENERATOR_VERSION} from synthetic text; "
            "they contain no private or third-party content and are correctness-only.\n"
        ).encode(),
    }
    files: list[CorpusFile] = []
    for name, content in payloads.items():
        path = directory / name
        _write_atomic(path, content)
        if name != "PROVENANCE.md":
            files.append(CorpusFile(name, path.stat().st_size, sha256(path)))
    manifest = CorpusManifest(SCHEMA_VERSION, GENERATOR_VERSION, "ingest-format-smoke",
                              "multi-format parser correctness smoke only", seed, tuple(files))
    manifest_path = directory / "manifest.json"
    write_json_atomic(manifest_path, manifest.to_dict())
    return manifest_path


def _load_counts(path: Path) -> dict[str, int]:
    payload = json.loads(path.read_text(encoding="utf-8"))
    if isinstance(payload, dict) and "documents" in payload:
        payload = payload["documents"]
    if not isinstance(payload, dict):
        raise CorpusError("counts JSON must be an object mapping file names to counts")
    return {str(key): value for key, value in payload.items()}


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Generate and calibrate deterministic ingestion corpora")
    subparsers = parser.add_subparsers(dest="command", required=True)
    generate = subparsers.add_parser("generate")
    generate.add_argument("name", choices=[*CORPUS_SPECS, "ingest-format-smoke"])
    generate.add_argument("--seed", type=int, default=20260728)
    generate.add_argument("--output-root", type=Path, default=DEFAULT_CORPUS_ROOT)
    verify = subparsers.add_parser("verify")
    verify.add_argument("manifest", type=Path)
    freeze = subparsers.add_parser("freeze")
    freeze.add_argument("manifest", type=Path)
    freeze.add_argument("--counts", type=Path, required=True)
    args = parser.parse_args(argv)
    if args.command == "generate":
        path = (generate_format_smoke(args.output_root, args.seed) if args.name == "ingest-format-smoke"
                else generate_text_corpus(args.name, args.output_root, args.seed))
        print(path)
    elif args.command == "verify":
        print(json.dumps(verify_corpus(args.manifest).to_dict(), ensure_ascii=False, indent=2))
    else:
        print(json.dumps(freeze_chunk_counts(args.manifest, _load_counts(args.counts)).to_dict(),
                         ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
