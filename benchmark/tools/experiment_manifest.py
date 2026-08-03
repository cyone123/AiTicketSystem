"""Capture a secret-safe experiment environment manifest."""

from __future__ import annotations

import argparse
import json
import os
import platform
import re
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Mapping, Sequence
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit


SCHEMA_VERSION = "1.0"
REDACTED = "<redacted>"
_SENSITIVE_KEY = re.compile(
    r"(?:password|passwd|secret|(?:^|[_-]|access|refresh|admin|auth)token(?:$|[_-])|api[_-]?key|authorization|credential|private[_-]?key)",
    re.I,
)


def run_command(command: Sequence[str], cwd: Path | None = None) -> str | None:
    try:
        completed = subprocess.run(command, cwd=cwd, capture_output=True, text=True, timeout=10, check=False)
    except (OSError, subprocess.SubprocessError):
        return None
    output = (completed.stdout or completed.stderr).strip()
    return output or None


def _redact_url(value: str) -> str:
    # Also covers nested schemes such as jdbc:mysql://user:password@host/db.
    value = re.sub(r"(?<=://)[^/@\s:]+:[^/@\s]+@", f"{REDACTED}@", value)
    try:
        parts = urlsplit(value)
    except ValueError:
        return value
    if not parts.scheme:
        return value
    netloc = parts.netloc
    if "@" in netloc:
        hostname = parts.hostname or ""
        port = f":{parts.port}" if parts.port else ""
        netloc = f"{REDACTED}@{hostname}{port}"
    query = urlencode([
        (query_key, REDACTED if _SENSITIVE_KEY.search(query_key) else query_value)
        for query_key, query_value in parse_qsl(parts.query, keep_blank_values=True)
    ])
    return urlunsplit((parts.scheme, netloc, parts.path, query, parts.fragment))


def sanitize(value: Any, key: str = "") -> Any:
    if _SENSITIVE_KEY.search(key):
        return REDACTED
    if isinstance(value, Mapping):
        return {str(child_key): sanitize(child_value, str(child_key)) for child_key, child_value in value.items()}
    if isinstance(value, list):
        return [sanitize(item) for item in value]
    if isinstance(value, tuple):
        return [sanitize(item) for item in value]
    if isinstance(value, str):
        return _redact_url(value)
    return value


def _memory_info() -> dict[str, int] | None:
    try:
        import psutil  # type: ignore
    except ImportError:
        return None
    memory = psutil.virtual_memory()
    return {"totalBytes": memory.total, "availableBytes": memory.available}


def _git_info(repo: Path) -> dict[str, Any]:
    commit = run_command(("git", "rev-parse", "HEAD"), repo)
    branch = run_command(("git", "branch", "--show-current"), repo)
    status = run_command(("git", "status", "--porcelain"), repo)
    return {"commit": commit, "branch": branch, "dirty": bool(status), "statusPorcelain": status or ""}


def build_manifest(repo: Path, parameters: Mapping[str, Any]) -> dict[str, Any]:
    java_version = run_command(("java", "-version"))
    return {
        "schemaVersion": SCHEMA_VERSION,
        "generatedAtUtc": datetime.now(timezone.utc).isoformat().replace("+00:00", "Z"),
        "git": _git_info(repo),
        "system": {
            "os": platform.system(), "osRelease": platform.release(), "osVersion": platform.version(),
            "machine": platform.machine(), "processor": platform.processor(),
            "logicalCpuCount": os.cpu_count(), "memory": _memory_info(),
        },
        "runtimes": {"python": platform.python_version(), "pythonExecutable": sys.executable,
                     "java": java_version.splitlines()[0] if java_version else None},
        "parameters": sanitize(parameters),
    }


def _parse_parameter(value: str) -> tuple[str, Any]:
    if "=" not in value:
        raise argparse.ArgumentTypeError("parameter must be KEY=VALUE")
    key, raw = value.split("=", 1)
    if not key:
        raise argparse.ArgumentTypeError("parameter key cannot be empty")
    try:
        parsed = json.loads(raw)
    except json.JSONDecodeError:
        parsed = raw
    return key, parsed


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=Path.cwd())
    parser.add_argument("--output", "-o", required=True, type=Path)
    parser.add_argument("--parameter", "-p", action="append", default=[], type=_parse_parameter)
    parser.add_argument("--parameters-json", type=Path)
    args = parser.parse_args(argv)
    parameters: dict[str, Any] = {}
    if args.parameters_json:
        loaded = json.loads(args.parameters_json.read_text(encoding="utf-8"))
        if not isinstance(loaded, dict):
            parser.error("--parameters-json must contain a JSON object")
        parameters.update(loaded)
    parameters.update(dict(args.parameter))
    manifest = build_manifest(args.repo.resolve(), parameters)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
