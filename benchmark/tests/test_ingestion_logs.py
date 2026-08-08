import tempfile
import unittest
from pathlib import Path

from benchmark.ingestion.logs import (
    LogParseError,
    aggregate_ingestion_logs,
    parse_log_files,
    parse_metric_line,
)

DOCUMENT = "INFO 文档入库指标: jobId={job}, documentId={doc}, title=x.txt, ingestVersion=v{job}, success={success}, ingestionDurationMs=1000, parsingDurationMs=10, preprocessingDurationMs=20, embeddingDurationMs=400, embeddingBatchCount=2, pgVectorWriteDurationMs=100, pgVectorWriteBatchCount=1, elasticsearchWriteDurationMs=0, elasticsearchWriteBatchCount=0, chunkCount=50"
BATCH = "INFO 文档批量索引指标: batchId=b1, settled=true, requestedCount=2, submittedCount=2, rejectedCount=0, successCount=2, failedCount=0, unresolvedCount=0, totalDurationMs=1100, averageDocumentDurationMs=900, maxDocumentDurationMs=1000, slowestDocumentId=10, averageQueueWaitMs=20, totalAttemptCount=2"


def mapping():
    return {"batchId": "b1", "requestedCount": 2, "submittedCount": 2,
            "results": [{"documentId": "10", "job": {"id": "1"}}, {"documentId": "20", "job": {"id": "2"}}]}


class LogParserTests(unittest.TestCase):
    def test_success_reordered_and_unrelated_records_are_correlated_by_mapping_only(self):
        lines = [DOCUMENT.format(job=99, doc=99, success="true"), BATCH,
                 DOCUMENT.format(job=2, doc=20, success="true"),
                 DOCUMENT.format(job=1, doc=10, success="true")]
        records = [parse_metric_line(line) for line in lines]
        report = aggregate_ingestion_logs(records, mapping(), runner_duration_ms=1100,
                                          jobs=[{"id": "1", "status": "SUCCEEDED", "attemptCount": 1},
                                                {"id": "2", "status": "SUCCEEDED", "attemptCount": 1}])
        self.assertEqual([1, 2], [item["jobId"] for item in report["documents"]])
        self.assertEqual(1, report["unrelatedRecordCount"])
        self.assertTrue(report["crossCheckPassed"])
        self.assertIn("wall clock", report["wallClock"]["throughputDenominator"])

    def test_failed_partial_duplicate_and_missing_summary_emit_discrepancies(self):
        duplicate_records = [parse_metric_line(DOCUMENT.format(job=1, doc=10, success="false")),
                             parse_metric_line(DOCUMENT.format(job=1, doc=10, success="false"))]
        report = aggregate_ingestion_logs(duplicate_records, mapping(), jobs=[
            {"id": "1", "status": "FAILED", "attemptCount": 3},
            {"id": "2", "status": "RUNNING", "attemptCount": 1},
        ])
        types = {item["type"] for item in report["discrepancies"]}
        self.assertTrue({"duplicate-document-summary", "missing-document-summary", "missing-batch-summary"}.issubset(types))
        self.assertFalse(report["crossCheckPassed"])

    def test_malformed_record_is_retained_as_parse_error(self):
        with self.assertRaises(LogParseError):
            parse_metric_line("文档入库指标: jobId=abc")
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "backend.log"
            path.write_text("文档批量索引指标: batchId=b1\n", encoding="utf-8")
            records, errors = parse_log_files([path])
            self.assertEqual([], records)
            self.assertEqual(1, len(errors))

    def test_duration_and_count_mismatches_are_structured(self):
        records = [parse_metric_line(DOCUMENT.format(job=1, doc=10, success="true")),
                   parse_metric_line(DOCUMENT.format(job=2, doc=20, success="true")), parse_metric_line(BATCH)]
        report = aggregate_ingestion_logs(records, mapping(), runner_duration_ms=5000,
                                          jobs=[{"status": "SUCCEEDED", "attemptCount": 2},
                                                {"status": "FAILED", "attemptCount": 1}], tolerance=.1,
                                          duration_tolerance_ms=100)
        self.assertIn("duration-mismatch", {item["type"] for item in report["discrepancies"]})
        self.assertIn("count-mismatch", {item["type"] for item in report["discrepancies"]})


if __name__ == "__main__":
    unittest.main()
