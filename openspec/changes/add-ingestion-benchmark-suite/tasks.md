## 1. Benchmark Module And Matrix

- [x] 1.1 Create the `benchmark/ingestion/` package, result-directory conventions, CLI entry points, and benchmark-only dependency file.
- [x] 1.2 Define typed models for corpus manifests, experiment groups, rounds, batch/job mappings, correctness results, and report eligibility.
- [x] 1.3 Add `experiment-matrix.yaml` containing the frozen A0-A4 contribution groups plus W/C/F, EB/VB, Elasticsearch, and R0/R1/R2 group definitions from the plan.
- [x] 1.4 Implement matrix loading, default resolution, environment-variable mapping, duplicate/unknown-field checks, positive range validation, and rejection of obsolete `document-concurrency`.
- [x] 1.5 Add unit tests proving valid groups resolve deterministically and invalid/ambiguous/model-mode configurations fail before execution.

## 2. Deterministic Performance Corpora

- [x] 2.1 Implement a seed-driven text corpus generator for `ingest-medium-24`, `ingest-large-1`, and `ingest-real-8` with document-local unique section identifiers.
- [x] 2.2 Emit an atomic corpus manifest containing generator version, seed, purpose, file names, byte sizes, and SHA-256 checksums.
- [x] 2.3 Add calibration support that records observed post-preprocessing chunk counts per document and freezes the expected total without estimating from raw characters.
- [x] 2.4 Add or generate small deterministic TXT/Markdown/PDF/DOCX fixtures for correctness-only parser smoke coverage with documented provenance.
- [x] 2.5 Add tests for repeated-generation identity, changed-seed differences, checksum verification, unique content, and frozen chunk-count manifest updates.

## 3. Ingestion Runner And Backend Lifecycle

- [x] 3.1 Extend the benchmark API client with authenticated document upload, batch-ingest submission, and ingestion-job status operations using the existing Result envelope checks.
- [x] 3.2 Implement a round runner that creates fresh run documents, persists `batch-result.json` immediately, polls all submitted jobs to terminal state, and exports atomic `jobs.csv`/JSON artifacts.
- [x] 3.3 Implement warm-up versus measured-round handling, deterministic run IDs, explicit rerun behavior, and interruption-safe resume without duplicate evidence merging.
- [x] 3.4 Integrate existing experiment-manifest and resource-sampler conventions so every round records corpus identity, effective parameters, environment, Git state, and Java resource samples.
- [x] 3.5 Add a PowerShell lifecycle wrapper that applies one group's startup-bound environment, starts the benchmark backend, waits for readiness, invokes the runner, and captures startup/backend logs.
- [x] 3.6 Make lifecycle shutdown track and terminate only the spawned backend PID, including timeout/error paths, and add tests or script-level checks that unrelated Java processes are never targeted.
- [x] 3.7 Add runner tests with fake HTTP responses for API failures, terminal polling, timeout, interruption, completed-round resume, and explicit rerun behavior.

## 4. Ingestion Log Aggregation

- [x] 4.1 Implement a parser for `文档入库指标` records that extracts identifiers, success, chunk count, phase durations, and all embedding/PgVector/Elasticsearch batch counts.
- [x] 4.2 Implement a parser for `文档批量索引指标` records that extracts submitted/terminal counts, total wall-clock duration, document duration summary, queue wait, and attempts.
- [x] 4.3 Join parsed records only through the persisted batch/job mapping and exclude unrelated interleaved ingestion logs.
- [x] 4.4 Cross-check runner, durable-job, and backend-summary durations/counts with a configurable tolerance and emit structured discrepancies instead of selecting one source silently.
- [x] 4.5 Add fixtures and tests for successful, failed, partial, reordered, duplicated, malformed, missing-summary, and unrelated-log cases.

## 5. Correctness Validation

- [x] 5.1 Add benchmark-only MySQL, PgVector, and Elasticsearch read clients/configuration with environment-based credentials and recursive secret redaction.
- [x] 5.2 Validate submitted/success/failed/unresolved/attempt counts and source-document ready-version publication for every round.
- [x] 5.3 Validate PgVector current-version row counts, frozen expected chunk counts, ingest-version identity, and chunk-index uniqueness per document.
- [x] 5.4 Validate PgVector/Elasticsearch current-version parity when Elasticsearch is enabled and skip ES checks explicitly when disabled.
- [x] 5.5 Write atomic `correctness.json` containing every invariant, affected identifiers, pass/fail status, and performance-inclusion decision while preserving invalid-run evidence.
- [x] 5.6 Add unit tests for passing vector-only rounds, retries, incomplete jobs, wrong ready versions, row-count mismatches, duplicate chunk identities, ES mismatches, and redacted failures.

## 6. Safe Benchmark Cleanup

- [x] 6.1 Implement resolved-target validation that requires the benchmark profile, explicit acknowledgment, configured benchmark markers, and exact database/table/index/result paths.
- [x] 6.2 Refuse known production/default resource names, unresolved variables, repository/workspace roots, paths outside `benchmark/results`, broad database targets, and non-benchmark endpoints.
- [x] 6.3 Implement dry-run output and run-scoped cleanup for known documents/jobs/version rows/index records, plus a separately acknowledged option for dedicated benchmark table/index removal.
- [x] 6.4 Make cleanup idempotent and ensure report generation never invokes cleanup implicitly.
- [x] 6.5 Add tests proving valid isolated targets resolve exactly and every unsafe table, index, path, profile, endpoint, and missing-acknowledgment case fails closed without mutation.

## 7. Statistics And Reporting

- [x] 7.1 Implement group statistics for median batch duration/throughput, range, coefficient of variation, per-document P50/P95, resource summaries, speedup, duration reduction, and parallel efficiency.
- [x] 7.2 Enforce sample-size rules: no batch P95 from five rounds, unstable marking above 5% throughput CV, and recommendation to expand unstable groups to ten rounds.
- [x] 7.3 Implement A0-A4 sequential marginal contribution and A0-to-A4 combined-improvement comparisons without presenting order-dependent deltas as independent causality.
- [x] 7.4 Implement Mock versus real-provider labeling and resume-candidate eligibility checks that withhold claims for invalid, incomplete, noisy, undersampled, or ambiguous evidence.
- [x] 7.5 Extend report rendering to include matrices, corpus/model/environment facts, correctness results, source artifact links, limitations, and evidence-backed candidate wording.
- [x] 7.6 Add tests for percentile/sample rules, CV thresholds, comparison formulas, invalid-round exclusion, Mock claim restrictions, missing artifacts, and stable eligible reports.

## 8. Documentation And Verification

- [x] 8.1 Update `benchmark/README.md` with ingestion corpus generation, matrix validation, lifecycle commands, artifact layout, safety requirements, and Mock/real interpretation boundaries.
- [x] 8.2 Add a report skeleton at `docs/ingestion-benchmark-report.md` that contains no measured numbers until formal validated artifacts exist.
- [x] 8.3 Run the benchmark Python unit tests and retain the command/result summary.
- [x] 8.4 Run relevant backend tests to confirm benchmark additions do not change ingestion, versioning, or worker behavior.
- [x] 8.5 Execute one explicitly non-formal isolated smoke suite with a tiny corpus, one warm-up, and one measured A0/A4 round; verify complete artifacts, cleanup refusal guards, correctness pass, and report rendering.
- [x] 8.6 Compare the implemented matrix and report eligibility logic against `docs/ingestion-benchmark-plan.md`, documenting any intentional deviation before formal experiments begin.
