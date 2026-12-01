import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from benchmark.ingestion.cleanup import (
    ACKNOWLEDGMENT,
    CleanupRefused,
    cleanup_plan,
    resolve_targets,
)
from benchmark.ingestion.correctness import validate_round
from benchmark.tools.experiment_manifest import REDACTED, sanitize


def fixtures():
    batch = {"requestedCount": 1, "submittedCount": 1,
             "results": [{"documentId": "10", "job": {"id": "1"}}]}
    jobs = [{"id": "1", "documentId": "10", "status": "SUCCEEDED", "attemptCount": 1,
             "ingestVersion": "v1"}]
    sources = [{"id": "10", "readyIngestVersion": "v1"}]
    vectors = [{"sourceDocumentId": "10", "ingestVersion": "v1", "chunkIndex": "0", "hasEmbedding": True},
               {"sourceDocumentId": "10", "ingestVersion": "v1", "chunkIndex": "1", "hasEmbedding": True}]
    return batch, jobs, sources, vectors


class CorrectnessTests(unittest.TestCase):
    def validate(self, **changes):
        batch, jobs, sources, vectors = fixtures()
        return validate_round(changes.get("batch", batch), changes.get("jobs", jobs),
                              changes.get("sources", sources), changes.get("vectors", vectors),
                              {"10": 2}, allow_retries=changes.get("allow_retries", False))

    def test_passing_elasticsearch_round(self):
        result = self.validate()
        self.assertTrue(result.passed)

    def test_retries_incomplete_wrong_version_count_and_duplicate_fail(self):
        _, jobs, _, vectors = fixtures()
        cases = [
            {"jobs": [{**jobs[0], "attemptCount": 2}]},
            {"jobs": [{**jobs[0], "status": "RUNNING"}]},
            {"sources": [{"id": "10", "readyIngestVersion": "wrong"}]},
            {"vectors": vectors[:1]},
            {"vectors": [vectors[0], dict(vectors[0])]},
        ]
        for changes in cases:
            with self.subTest(changes=changes):
                self.assertFalse(self.validate(**changes).passed)
        self.assertTrue(self.validate(jobs=[{**jobs[0], "attemptCount": 2}], allow_retries=True).passed)

    def test_elasticsearch_embeddings_and_current_versions_are_required(self):
        _, _, _, vectors = fixtures()
        self.assertFalse(self.validate(vectors=[{**vectors[0], "hasEmbedding": False}, vectors[1]]).passed)
        self.assertFalse(self.validate(vectors=[{**row, "ingestVersion": "old"} for row in vectors]).passed)

    def test_recursive_secret_redaction(self):
        payload = sanitize({"password": "p", "nested": [{"authorization": "Bearer secret"}],
                            "url": "mysql://user:secret@localhost/db?api_key=x"})
        self.assertEqual(REDACTED, payload["password"])
        self.assertEqual(REDACTED, payload["nested"][0]["authorization"])
        self.assertNotIn("secret", payload["url"])


class CleanupGuardTests(unittest.TestCase):
    def _env(self):
        return {
            "SPRING_PROFILES_ACTIVE": "benchmark",
            "BENCHMARK_MYSQL_URL": "jdbc:mysql://localhost:3306/ai_ticket_benchmark",
            "BENCHMARK_ELASTICSEARCH_URL": "http://localhost:9200",
            "BENCHMARK_ELASTICSEARCH_INDEX": "smartticket-rag-chunks-benchmark",
        }

    def test_exact_isolated_targets_resolve_and_dry_plan_is_non_mutating(self):
        with tempfile.TemporaryDirectory() as directory, patch.dict(os.environ, self._env(), clear=False):
            repo = Path(directory)
            run = repo / "benchmark" / "results" / "suite" / "A0-r1"
            run.mkdir(parents=True)
            targets = resolve_targets(repo, run, acknowledgment=ACKNOWLEDGMENT)
            plan = cleanup_plan(targets, {"documentIds": ["1"], "jobIds": ["2"], "ingestVersions": ["v"]},
                                delete_results=False, drop_dedicated=False)
            self.assertTrue(plan["idempotent"])
            self.assertTrue(run.exists())

    def test_profile_ack_path_endpoint_and_resource_names_fail_closed(self):
        with tempfile.TemporaryDirectory() as directory:
            repo = Path(directory); run = repo / "benchmark" / "results" / "suite" / "r"; run.mkdir(parents=True)
            cases = [
                ({"SPRING_PROFILES_ACTIVE": "default"}, ACKNOWLEDGMENT, run),
                (self._env(), "wrong", run),
                ({**self._env(), "BENCHMARK_ELASTICSEARCH_INDEX": "smartticket-rag-chunks"}, ACKNOWLEDGMENT, run),
                ({**self._env(), "BENCHMARK_MYSQL_URL": "jdbc:mysql://localhost:3306/ai_project"}, ACKNOWLEDGMENT, run),
                ({**self._env(), "BENCHMARK_ELASTICSEARCH_URL": "https://production.example"}, ACKNOWLEDGMENT, run),
                (self._env(), ACKNOWLEDGMENT, repo),
                (self._env(), ACKNOWLEDGMENT, repo / "benchmark" / "results"),
            ]
            for env, ack, path in cases:
                with self.subTest(env=env, path=path), patch.dict(os.environ, env, clear=True), self.assertRaises(CleanupRefused):
                    resolve_targets(repo, path, acknowledgment=ack)

    def test_lifecycle_script_never_targets_java_by_name_or_unowned_port(self):
        script = (Path(__file__).parents[1] / "ingestion" / "run-ingestion-group.ps1").read_text(encoding="utf-8")
        self.assertNotIn("Get-Process java", script)
        self.assertNotIn("taskkill", script.lower())
        self.assertIn("Test-DescendantProcess", script)
        self.assertIn("Stop-Process -Id $backendPid", script)


if __name__ == "__main__":
    unittest.main()
