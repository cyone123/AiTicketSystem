import json
import tempfile
import unittest
from pathlib import Path

from benchmark.ingestion.matrix import load_matrix
from benchmark.ingestion.report import build_suite_summary, render_markdown
from benchmark.ingestion.statistics import (
    aggregate_group,
    coefficient_of_variation,
    compare_groups,
    contribution_comparisons,
    load_round,
    percentile,
)


def round_record(throughput=100.0, duration=1000.0, valid=True):
    return {"path": "x", "valid": valid, "durationMs": duration, "throughput": throughput,
            "documentDurationsMs": [100, 200, 300], "queueWaitsMs": [10, 20, 30],
            "resource": {"cpuAverage": 20, "cpuPeak": 40, "rssAverageBytes": 1000,
                         "rssPeakBytes": 2000, "threadPeak": 10},
            "manifest": {"parameters": {}}, "correctness": {"passed": valid},
            "reason": None if valid else "failed"}


class StatisticsTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.matrix = load_matrix()

    def test_percentile_cv_and_five_round_batch_p95_rule(self):
        self.assertEqual(2.5, percentile([1, 2, 3, 4], .5))
        self.assertAlmostEqual(0, coefficient_of_variation([10, 10, 10]))
        summary = aggregate_group(self.matrix.group("A0"), [round_record() for _ in range(5)])
        self.assertIsNone(summary["durationMs"]["p95"])
        self.assertEqual(300, summary["documents"]["durationP95Ms"])
        self.assertTrue(summary["eligibility"]["eligible"])

    def test_noisy_undersampled_invalid_and_mock_label_restrict_claims(self):
        noisy = aggregate_group(self.matrix.group("A0"), [round_record(value) for value in [80, 90, 100, 110, 120]])
        self.assertTrue(noisy["unstable"])
        self.assertEqual(10, noisy["recommendMeasuredRounds"])
        self.assertFalse(noisy["eligibility"]["eligible"])
        undersampled = aggregate_group(self.matrix.group("A0"), [round_record() for _ in range(4)] + [round_record(valid=False)])
        self.assertFalse(undersampled["eligibility"]["eligible"])
        self.assertIn("可控 Mock", undersampled["eligibility"]["evidenceLabel"])
        real = aggregate_group(self.matrix.group("R0"), [round_record() for _ in range(3)])
        self.assertTrue(real["eligibility"]["eligible"])
        self.assertIn("真实", real["eligibility"]["evidenceLabel"])

    def test_comparison_formulas_and_sequential_labels(self):
        baseline = aggregate_group(self.matrix.group("A0"), [round_record(100, 2000) for _ in range(5)])
        candidate = aggregate_group(self.matrix.group("A4"), [round_record(200, 1000) for _ in range(5)])
        comparison = compare_groups(baseline, candidate, label="A0→A4", concurrency_multiple=4)
        self.assertEqual(2, comparison["speedup"])
        self.assertEqual(.5, comparison["durationReduction"])
        self.assertEqual(.5, comparison["parallelEfficiency"])
        groups = {"A0": baseline, "A1": candidate, "A2": candidate, "A3": candidate, "A4": candidate}
        comparisons = contribution_comparisons(groups)
        self.assertEqual("sequential marginal contribution (order-dependent)", comparisons[0]["interpretation"])
        self.assertEqual("combined improvement", comparisons[-1]["interpretation"])


class ReportTests(unittest.TestCase):
    def _write_round(self, root: Path, group_id: str, number: int, duration: int, chunks: int, valid=True):
        path = root / group_id / f"{group_id}-r{number}"; path.mkdir(parents=True)
        group = load_matrix().group(group_id)
        artifacts = {
            "manifest.json": {"parameters": {"measured": True, "group": group.to_dict()}},
            "batch-result.json": {"wallClockDurationMs": duration, "runnerObservedDurationMs": duration + 500},
            "jobs.json": [{"createTime": "2026-01-01 00:00:00", "startedAt": "2026-01-01 00:00:00",
                           "finishedAt": "2026-01-01 00:00:01"}],
            "correctness.json": {"passed": valid, "performanceIncluded": valid},
            "expected-chunks.json": {"10": chunks},
            "ingestion-log-summary.json": {"documents": [{"ingestionDurationMs": 750}]},
        }
        for name, payload in artifacts.items():
            (path / name).write_text(json.dumps(payload), encoding="utf-8")
        return path

    def test_missing_artifacts_are_excluded(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)
            (path / "manifest.json").write_text("{}", encoding="utf-8")
            loaded = load_round(path)
            self.assertFalse(loaded["valid"])
            self.assertIn("missing artifacts", loaded["reason"])

    def test_stable_eligible_report_emits_traceable_mock_candidate(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for number in range(1, 6):
                self._write_round(root, "A0", number, 2000, 100)
                self._write_round(root, "A4", number, 1000, 100)
            summary = build_suite_summary(root)
            report = render_markdown(summary)
            self.assertIn("可控 Mock Embedding 基准", report)
            self.assertIn("下降 50.0%", report)
            self.assertIn("顺序边际贡献", report)
            self.assertIn("correctness.json", report)

    def test_empty_report_contains_no_invented_numbers_and_no_cleanup_hook(self):
        with tempfile.TemporaryDirectory() as directory:
            summary = build_suite_summary(Path(directory))
            report = render_markdown(summary)
            self.assertIn("N/A", report)
            self.assertNotIn("DELETE_BENCHMARK_RUN", report)


if __name__ == "__main__":
    unittest.main()
