import importlib.util
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "benchmark" / "tools" / "render_report.py"
SPEC = importlib.util.spec_from_file_location("render_report", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(MODULE)


LOCUST_HEADER = (
    "Type,Name,Request Count,Failure Count,Median Response Time,Average Response Time,"
    "Min Response Time,Max Response Time,Average Content Size,Requests/s,Failures/s,50%,95%,100%\n"
)


class RenderReportTest(unittest.TestCase):
    def test_missing_optional_inputs_are_explicit_na(self):
        report = MODULE.render_report()
        self.assertIn("## 对话并发阶梯\n\nN/A", report)
        self.assertIn("## 故障注入与模型韧性\n\nN/A", report)
        self.assertIn("## 资源峰值\n\nN/A", report)
        self.assertNotIn("{{", report)

    def test_renders_all_artifact_types_without_inventing_resume_values(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            manifest = root / "manifest.json"
            chat = root / "chat-c20_stats.csv"
            ticket = root / "ticket-c50_stats.csv"
            logs = root / "logs.json"
            resources = root / "resources.csv"
            resilience = root / "resilience.jsonl"
            manifest.write_text(json.dumps({
                "title": "正式实验 run-1",
                "generatedAt": "2026-08-02T12:00:00+08:00",
                "environment": {"commit": "abc123", "profile": "benchmark"},
                "methodology": {"warmupMinutes": 2, "sampleMinutes": 10},
                "validity": {"status": "PASS", "mixedTraffic": False},
                "runs": [
                    {"kind": "conversation", "concurrency": 20, "locustStats": chat.name},
                    {"kind": "ticket", "scenario": "capacity", "concurrency": 50, "locustStats": ticket.name},
                ],
                "conclusions": ["C20 达到预注册门槛"],
            }, ensure_ascii=False), encoding="utf-8")
            chat.write_text(
                LOCUST_HEADER
                + "SSE,/chat TTFT,100,1,100,110,80,300,0,9.5,0.1,100,250,300\n"
                + "SSE,/chat stream-close,100,1,500,520,400,900,42,9.5,0.1,500,800,900\n",
                encoding="utf-8",
            )
            ticket.write_text(
                LOCUST_HEADER + ",Aggregated,500,2,80,90,30,400,20,45,0.2,80,180,400\n",
                encoding="utf-8",
            )
            logs.write_text(json.dumps({"records": 100, "latencyMs": {"modelTimeoutCount": 3}}), encoding="utf-8")
            resources.write_text("timestamp,cpu_percent,rss_mb\nt1,12.5,200\nt2,75.5,240\n", encoding="utf-8")
            resilience.write_text(json.dumps({
                "timestamp": "t2", "scenario": "F4", "snapshot": {
                    "modelId": "fault-injection", "circuitBreakerState": "OPEN",
                    "executionsStarted": 10, "successfulExecutions": 7, "failedExecutions": 3,
                    "retryEvents": 2, "timeoutEvents": 3, "shortCircuitedEvents": 4,
                    "fallbackTriggers": 3, "stateTransitions": 1,
                }
            }) + "\n", encoding="utf-8")

            report = MODULE.render_report(
                manifest_path=manifest,
                locust_paths=[chat, ticket],
                log_path=logs,
                resource_paths=[resources],
                resilience_paths=[resilience],
            )
            self.assertIn("99.00%*", report)
            self.assertIn("250", report)  # TTFT P95, sourced from the dedicated Locust row
            self.assertIn("99.60%*", report)
            self.assertIn("fault-injection", report)
            self.assertIn("OPEN", report)
            self.assertIn("cpu_percent | 75.5 | 2", report)
            self.assertIn("latencyMs.modelTimeoutCount | 3", report)
            self.assertIn("## 简历候选数字\n\nN/A", report)

    def test_cli_accepts_missing_optional_inputs(self):
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory) / "report.md"
            result = subprocess.run(
                [sys.executable, str(SCRIPT), "--output", str(output)],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertTrue(output.exists())
            self.assertIn("N/A", output.read_text(encoding="utf-8"))

    def test_observability_schemas_and_nested_result_are_supported(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            manifest = root / "manifest.json"
            logs = root / "aggregate.json"
            resources = root / "resources.csv"
            resilience = root / "resilience.jsonl"
            manifest.write_text(json.dumps({
                "generatedAtUtc": "2026-08-02T04:00:00Z",
                "git": {"commit": "deadbeef", "dirty": False},
                "system": {"logicalCpuCount": 8},
                "runtimes": {"python": "3.x", "java": "21"},
                "parameters": {"warmupSeconds": 120},
            }), encoding="utf-8")
            logs.write_text(json.dumps({
                "schemaVersion": "1.0",
                "summary": {"mainChat": {"count": 5, "numericFields": {
                    "timeoutEvents": {"count": 5, "p95": 1, "max": 1}
                }}},
            }), encoding="utf-8")
            resources.write_text(
                "timestampUtc,pid,processCpuPercent,rssBytes\n"
                "2026-08-02T04:00:00Z,123,10,1000\n"
                "2026-08-02T04:00:01Z,123,80,1500\n",
                encoding="utf-8",
            )
            # Exact resource_sampler shape: HTTP capture -> Result -> model snapshot.
            resilience.write_text(json.dumps({
                "timestampUtc": "2026-08-02T04:00:02Z", "url": "http://local", "httpStatus": 200,
                "ok": True, "data": {"code": 1, "message": "ok", "data": {
                    "modelId": "slow", "circuitBreakerState": "OPEN", "executionsStarted": 5,
                    "successfulExecutions": 2, "failedExecutions": 3, "retryEvents": 2,
                    "timeoutEvents": 3, "shortCircuitedEvents": 1, "fallbackTriggers": 3,
                    "stateTransitions": 1,
                }}, "error": None,
            }) + "\n", encoding="utf-8")
            report = MODULE.render_report(
                manifest_path=manifest, log_path=logs,
                resource_paths=[resources], resilience_paths=[resilience],
            )
            self.assertIn("git.commit | deadbeef", report)
            self.assertIn("warmupSeconds | 120", report)
            self.assertIn("summary.mainChat.numericFields.timeoutEvents.p95 | 1", report)
            self.assertIn("processCpuPercent | 80", report)
            self.assertNotIn("resources.csv | pid |", report)
            self.assertIn("slow | OPEN | 5 | 2 | 3 | 2 | 3 | 1 | 3 | 1", report)

    def test_single_run_manifest_parameters_supply_locust_metadata(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            manifest = root / "manifest.json"
            stats = root / "opaque_stats.csv"
            manifest.write_text(json.dumps({
                "parameters": {"scenario": "conversation", "concurrency": 37}
            }), encoding="utf-8")
            stats.write_text(
                LOCUST_HEADER + "SSE,/chat stream-close,10,0,40,50,10,90,1,2,0,40,80,90\n",
                encoding="utf-8",
            )
            report = MODULE.render_report(manifest_path=manifest, locust_paths=[stats])
            self.assertIn("opaque_stats.csv | 37 | 10 | 100.00%*", report)


if __name__ == "__main__":
    unittest.main()
