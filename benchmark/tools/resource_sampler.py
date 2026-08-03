"""Sample Java process/system resources and optionally poll resilience metrics."""

from __future__ import annotations

import argparse
import csv
import json
import os
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Sequence


CSV_FIELDS = (
    "timestampUtc", "pid", "processCpuPercent", "systemCpuPercent", "rssBytes", "vmsBytes",
    "threadCount", "handleCount", "systemMemoryTotalBytes", "systemMemoryAvailableBytes",
    "systemMemoryPercent",
)


def _psutil():
    try:
        import psutil  # type: ignore
    except ImportError as exc:
        raise RuntimeError("psutil is required: python -m pip install psutil") from exc
    return psutil


def utc_now() -> str:
    return datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")


def find_listening_pid(port: int, psutil_module: Any | None = None) -> int:
    ps = psutil_module or _psutil()
    matches = []
    for connection in ps.net_connections(kind="inet"):
        address = connection.laddr
        local_port = getattr(address, "port", address[1] if address else None)
        if local_port == port and connection.status == ps.CONN_LISTEN and connection.pid is not None:
            matches.append(connection.pid)
    if not matches:
        raise RuntimeError(f"no process is listening on port {port}")
    return min(matches)


def validate_java_process(pid: int, psutil_module: Any | None = None) -> Any:
    ps = psutil_module or _psutil()
    process = ps.Process(pid)
    name = process.name().lower()
    command = " ".join(process.cmdline()).lower()
    if "java" not in name and "java" not in command:
        raise RuntimeError(f"PID {pid} is not a Java process ({process.name()})")
    return process


def sample_resources(process: Any, psutil_module: Any | None = None) -> dict[str, Any]:
    ps = psutil_module or _psutil()
    memory = process.memory_info()
    system_memory = ps.virtual_memory()
    handle_method = getattr(process, "num_handles", None) or getattr(process, "num_fds", None)
    return {
        "timestampUtc": utc_now(),
        "pid": process.pid,
        "processCpuPercent": process.cpu_percent(interval=None),
        "systemCpuPercent": ps.cpu_percent(interval=None),
        "rssBytes": memory.rss,
        "vmsBytes": memory.vms,
        "threadCount": process.num_threads(),
        "handleCount": handle_method() if handle_method else None,
        "systemMemoryTotalBytes": system_memory.total,
        "systemMemoryAvailableBytes": system_memory.available,
        "systemMemoryPercent": system_memory.percent,
    }


def poll_json(url: str, token: str | None, timeout: float,
              authorization_prefix: str = "") -> dict[str, Any]:
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = f"{authorization_prefix}{token}"
    request = urllib.request.Request(url, headers=headers)
    timestamp = utc_now()
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            body = response.read().decode("utf-8")
            return {"timestampUtc": timestamp, "url": url, "httpStatus": response.status,
                    "ok": 200 <= response.status < 300, "data": json.loads(body), "error": None}
    except urllib.error.HTTPError as exc:
        return {"timestampUtc": timestamp, "url": url, "httpStatus": exc.code, "ok": False,
                "data": None, "error": str(exc)}
    except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
        return {"timestampUtc": timestamp, "url": url, "httpStatus": None, "ok": False,
                "data": None, "error": str(exc)}


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    target = parser.add_mutually_exclusive_group(required=True)
    target.add_argument("--pid", type=int)
    target.add_argument("--port", type=int, help="Locate the Java process listening on this port")
    parser.add_argument("--output", "-o", required=True, type=Path, help="Resource CSV path")
    parser.add_argument("--interval", type=float, default=1.0)
    parser.add_argument("--duration", type=float, help="Stop after this many seconds")
    parser.add_argument("--samples", type=int, help="Stop after this many samples")
    parser.add_argument("--resilience-url", help="Endpoint such as /benchmark/resilience/models")
    parser.add_argument("--resilience-output", type=Path, help="JSONL output for endpoint snapshots")
    parser.add_argument("--token-env", default="BENCHMARK_ADMIN_TOKEN",
                        help="Environment variable containing the admin JWT")
    parser.add_argument(
        "--authorization-prefix",
        default=os.environ.get("BENCHMARK_AUTHORIZATION_PREFIX", ""),
        help="Authorization value prefix; current backend default is empty (use 'Bearer ' only behind a proxy that requires it)",
    )
    parser.add_argument("--http-timeout", type=float, default=3.0)
    args = parser.parse_args(argv)
    if args.interval <= 0 or (args.duration is not None and args.duration <= 0) or (args.samples is not None and args.samples <= 0):
        parser.error("interval, duration and samples must be positive")
    if bool(args.resilience_url) != bool(args.resilience_output):
        parser.error("--resilience-url and --resilience-output must be provided together")

    ps = _psutil()
    pid = args.pid if args.pid is not None else find_listening_pid(args.port, ps)
    process = validate_java_process(pid, ps)
    process.cpu_percent(interval=None)
    ps.cpu_percent(interval=None)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    if args.resilience_output:
        args.resilience_output.parent.mkdir(parents=True, exist_ok=True)
        args.resilience_output.write_text("", encoding="utf-8")
    started = time.monotonic()
    count = 0
    try:
        with args.output.open("w", newline="", encoding="utf-8") as csv_stream:
            writer = csv.DictWriter(csv_stream, fieldnames=CSV_FIELDS)
            writer.writeheader()
            while True:
                writer.writerow(sample_resources(process, ps))
                csv_stream.flush()
                if args.resilience_url:
                    snapshot = poll_json(
                        args.resilience_url,
                        os.environ.get(args.token_env),
                        args.http_timeout,
                        args.authorization_prefix,
                    )
                    with args.resilience_output.open("a", encoding="utf-8") as jsonl_stream:
                        jsonl_stream.write(json.dumps(snapshot, ensure_ascii=False) + "\n")
                count += 1
                if args.samples is not None and count >= args.samples:
                    break
                elapsed = time.monotonic() - started
                if args.duration is not None and elapsed >= args.duration:
                    break
                sleep_for = args.interval - (elapsed % args.interval)
                if args.duration is not None:
                    sleep_for = min(sleep_for, max(0, args.duration - elapsed))
                time.sleep(sleep_for)
    except KeyboardInterrupt:
        pass
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
