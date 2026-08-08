import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from benchmark.common.api import ApiContractError, ControlPlane
from benchmark.common.config import AuthConfig
from benchmark.ingestion.runner import (
    IngestionRoundRunner,
    RunnerError,
    _select_output,
    _valid_completed_round,
)


class FakeResponse:
    def __init__(self, payload, status_code=200):
        self.payload = payload
        self.status_code = status_code

    def json(self):
        return self.payload


class FakeSession:
    def __init__(self, responses):
        self.responses = list(responses)
        self.headers = {}

    def post(self, *args, **kwargs):
        return self.responses.pop(0)

    def request(self, *args, **kwargs):
        return self.responses.pop(0)


class ApiClientTests(unittest.TestCase):
    def test_result_envelope_failure_is_not_treated_as_success(self):
        client = ControlPlane(FakeSession([FakeResponse({"code": 0, "message": "denied"})]),
                              "http://localhost", AuthConfig("a", "b"), timeout=(1, 1), experiment_id="e")
        with self.assertRaises(ApiContractError):
            client.batch_ingest([1])

    def test_batch_and_job_contracts_are_checked(self):
        session = FakeSession([
            FakeResponse({"code": 1, "data": {"batchId": "b", "submittedCount": 1}}),
            FakeResponse({"code": 1, "data": {"id": "1", "status": "SUCCEEDED"}}),
        ])
        client = ControlPlane(session, "http://localhost", AuthConfig("a", "b"),
                              timeout=(1, 1), experiment_id="e")
        self.assertEqual("b", client.batch_ingest([1])["batchId"])
        self.assertEqual("SUCCEEDED", client.get_ingest_job("1")["status"])


class PollClient:
    def __init__(self, states, interrupt=False):
        self.states = list(states)
        self.interrupt = interrupt

    def get_ingest_job(self, job_id):
        if self.interrupt:
            raise KeyboardInterrupt()
        value = self.states.pop(0) if len(self.states) > 1 else self.states[0]
        return {"id": str(job_id), "documentId": "10", "status": value, "attemptCount": 1}


class RunnerTests(unittest.TestCase):
    def batch(self):
        return {"submittedCount": 1, "results": [{"documentId": "10", "job": {"id": "1"}}]}

    def test_terminal_poll_exports_atomic_json_and_csv(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            runner = IngestionRoundRunner(PollClient(["RUNNING", "SUCCEEDED"]), poll_interval=.001, timeout_seconds=1)
            jobs = runner._poll(self.batch(), root)
            self.assertEqual("SUCCEEDED", jobs[0]["status"])
            self.assertTrue((root / "jobs.json").exists())
            self.assertTrue((root / "jobs.csv").exists())
            self.assertFalse(any(path.suffix == ".tmp" for path in root.iterdir()))

    def test_timeout_and_interruption_surface_without_mutating_other_rounds(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with patch("benchmark.ingestion.runner.time.sleep", return_value=None), self.assertRaises(RunnerError):
                IngestionRoundRunner(PollClient(["RUNNING"]), poll_interval=0, timeout_seconds=0)._poll(self.batch(), root)
            with self.assertRaises(KeyboardInterrupt):
                IngestionRoundRunner(PollClient([], interrupt=True))._poll(self.batch(), root)

    def test_completed_round_resume_and_explicit_rerun_are_unambiguous(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory); direct = root / "A0-r1"; direct.mkdir()
            (direct / "correctness.json").write_text(json.dumps({"passed": True, "performanceIncluded": True}), encoding="utf-8")
            self.assertTrue(_valid_completed_round(direct))
            self.assertEqual(direct, _select_output(root, "A0-r1", False))
            self.assertEqual(root / "A0-r1-rerun-1", _select_output(root, "A0-r1", True))
            (root / "A0-r1-rerun-1").mkdir()
            self.assertEqual(root / "A0-r1-rerun-2", _select_output(root, "A0-r1", True))

    def test_invalid_batch_mapping_fails_before_polling(self):
        with tempfile.TemporaryDirectory() as directory, self.assertRaises(RunnerError):
            IngestionRoundRunner(PollClient(["SUCCEEDED"]))._poll(
                {"submittedCount": 2, "results": [{"job": {"id": "1"}}]}, Path(directory)
            )


if __name__ == "__main__":
    unittest.main()
