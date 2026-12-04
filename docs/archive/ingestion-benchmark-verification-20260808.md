# Ingestion benchmark implementation verification

Date: 2026-08-08 (Asia/Shanghai)

## Automated tests

```powershell
python -m compileall -q benchmark
python -m unittest discover -s benchmark/tests -v
```

Result: 35 tests passed, 0 failures. The ingestion-specific subset contains 30 tests covering matrix validation,
deterministic corpus generation, API contracts, polling/timeout/interruption/rerun, metric parsing and correlation,
correctness invariants, recursive redaction, cleanup refusal, statistics, report eligibility, and rendering.

```powershell
mvn test '-Dtest=DocumentIngestBatchMetricsServiceTest,DocumentIngestJobServiceTest,SourceDocumentServiceImplTest,DocumentEmbeddingExecutorTest,EmbeddingStoreIngestorUtilsTest,ReadyDocumentContentRetrieverTest,PrioritySeparatorDocumentSplitterTest,DocumentPreprocessingServiceIngestionTest,DocumentMetadataBuilderTest,BoundedEmbeddingPipelineTest,MockEmbeddingModelTest,ElasticsearchChunkDocumentTest'
```

Result: 38 tests passed, 0 failures/errors/skips; Maven build succeeded. The Aliyun mirror emitted missing-checksum
warnings for Bouncy Castle metadata, but dependency resolution and tests completed normally.

The lifecycle PowerShell file was also parsed with `System.Management.Automation.Language.Parser`; no syntax errors
were reported.

## Non-formal isolated smoke

Matrix: `benchmark/ingestion/smoke-matrix.yaml`.

Environment: benchmark-only MySQL database, Redis DB 15, a temporary local `pgvector/pgvector:pg16` container on
`127.0.0.1:55432`, Elasticsearch disabled, Mock Embedding delay 25 ms. The corpus contained deterministic TXT,
Markdown, PDF, and DOCX fixtures. A dedicated temporary MySQL principal and application admin were created only in
the benchmark database and removed afterward.

- A0: one calibration warm-up and one measured rerun passed every correctness invariant.
- A4: one warm-up and one measured round passed every correctness invariant.
- Every valid round produced manifest, batch response, job JSON/CSV, log summary, expected chunks, resources, and
  correctness artifacts.
- The first A0 measured attempt was deliberately preserved as invalid evidence after it exposed an overly strict
  short-run timing cross-check. The corrected rule combines 10% relative tolerance with a 1500 ms absolute polling
  observation tolerance; formal medium runs remain governed by the relative threshold.
- Report rendering yielded zero formal-valid rounds and no candidate claim because `non-formal-smoke` is excluded.
- A valid cleanup target produced a mutation-free dry-run plan; a production-style `handbook` table target failed
  closed. Run-scoped cleanup then removed all known smoke jobs, source documents, and vector rows while retaining
  result artifacts.
- The temporary PgVector container and temporary MySQL identities were removed, and Docker Desktop was restored to
  its original stopped state.

Artifacts are retained under `benchmark/results/ingestion-20260808/` in this workspace. They are explicitly
non-formal and must not be used as performance or resume evidence.

## Plan comparison and intentional deviations

- A0-A4, W/C/F, EB/VB, Elasticsearch E0/E25/E50/E100/E200, and R0/R1/R2 match the frozen plan.
- Q1/Q4/Q8/Q16 and P2/P4/P8/P16 are added as P2 extensions because the plan lists queue-capacity and PgVector-pool
  experiments as conditional P2 work but does not freeze their exact values.
- Corpus manifests freeze only observed preprocessing chunk counts. The generator's section count remains a scale
  target, never a substitute for calibration.
- Short smoke rounds can complete within one MySQL `DATETIME` second and therefore produce a backend batch duration
  of 0 ms. They remain correctness-only and are excluded from statistics. Formal corpora are long enough for this
  precision limit not to apply; any zero-duration measured formal round is ineligible.
- Real-provider groups require three valid rounds, explicit provider/model/API endpoint metadata, mock disablement,
  quota availability, and a tuned R2 matrix override. No external provider call was made during implementation.
