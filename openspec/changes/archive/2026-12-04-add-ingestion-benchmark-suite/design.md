## Context

The production ingestion pipeline already exposes the mechanisms that need to be measured: fixed document workers, globally bounded embedding execution, a per-document in-flight window, independent embedding/PgVector/Elasticsearch batch sizes, versioned writes, and per-document timing logs. The benchmark profile also supplies deterministic local chat and embedding models, isolated storage names, environment manifests, process resource sampling, and report helpers.

The missing layer is ingestion-specific experiment orchestration. Existing benchmark traffic focuses on chat, resilience, and ticket scenarios; its log aggregator does not parse `文档入库指标` or `文档批量索引指标`. The current quality-evaluation corpus is intentionally small and must not be reused as a throughput corpus. Executor-backed settings are read when Spring beans are constructed, so experiment groups that change worker or embedding concurrency require a backend restart.

The experiment protocol and frozen matrices are defined in `docs/ingestion-benchmark-plan.md`. This change implements the tooling and evidence contract needed to execute that protocol; it does not run the formal experiments or change production ingestion behavior.

## Goals / Non-Goals

**Goals:**

- Generate deterministic, checksummed ingestion corpora whose post-preprocessing chunk counts can be frozen and compared across groups.
- Execute declarative experiment groups and rounds while recording every effective ingestion parameter and environment fact.
- Submit batch ingestion, poll durable jobs to terminal state, and correlate batch, job, source-document, log, resource, and storage-validation artifacts.
- Parse existing ingestion logs into machine-readable batch and per-document metrics without treating cumulative concurrent work time as wall-clock time.
- Reject invalid runs before they enter performance aggregates.
- Clean only explicitly isolated benchmark resources and make unsafe targets fail closed.
- Render group comparisons, statistical stability, limitations, and resume candidate figures from traceable artifacts.
- Reuse existing benchmark configuration, API, artifact, resource-sampling, and reporting conventions where practical.

**Non-Goals:**

- Changing document chunking, embedding, worker, lease, retry, ready-version, or retrieval semantics.
- Adding production ingestion endpoints solely for benchmark convenience.
- Automatically editing `resume.md` after a run.
- Treating Mock absolute throughput as real-provider capacity.
- General fault-injection or crash-recovery benchmarking for ingestion workers.
- Provisioning production databases or downloading private corpora.

## Decisions

### Use a declarative matrix as the experiment source of truth

Store group definitions in a versioned YAML file under `benchmark/ingestion/`. Each group declares corpus, model mode, W/C/Q/F/EB/VB/ESB/P, Elasticsearch state, warm-up count, measured round count, and expected correctness rules. The runner validates the matrix before touching the backend.

This is preferred over separate handwritten scripts for every group because A0-A4, concurrency sweeps, batch-size sweeps, and real-provider confirmation share the same lifecycle. A declarative matrix also makes accidental multi-variable changes visible in review and keeps the exact executed configuration in the manifest.

The matrix validator will reject unknown parameters, the obsolete `document-concurrency` key, duplicate group IDs, invalid positive integer ranges, incompatible Elasticsearch settings, and attempts to label Mock runs as real-provider confirmation.

### Split orchestration between a Python runner and a PowerShell lifecycle wrapper

The Python runner owns API calls, polling, artifact writing, log parsing, validation, and reporting. A repository PowerShell wrapper owns backend process startup/restart because executor and Hikari settings are startup-bound and the primary supported developer environment is Windows.

The wrapper starts the backend with an explicit benchmark profile and group-specific environment, waits for readiness, invokes the Python runner for warm-up and measured rounds, and terminates only the process it started. It MUST NOT discover and kill arbitrary Java processes or services by port.

This split keeps metric logic testable in Python while making process ownership explicit and safe. A future cross-platform wrapper can invoke the same Python runner without changing artifact contracts.

### Keep corpus generation separate from quality datasets

Add a deterministic generator for `ingest-medium-24`, `ingest-large-1`, and `ingest-real-8`. Generated paragraphs contain unique deterministic identifiers so document-local deduplication does not collapse the workload. A corpus manifest records seed, generator version, per-file SHA-256, byte size, and expected purpose.

The generator will not guess the final chunk count. A calibration/smoke run records observed post-preprocessing chunk counts, and the frozen count becomes an input to later correctness validation. Multi-format smoke fixtures remain correctness-only and are not mixed into throughput comparisons.

Generated performance data is preferred over repeatedly copying the RAG golden dataset because the golden corpus is too small to saturate the pipeline and serves a different quality-validation purpose.

### Correlate with existing batch and job identifiers

The batch API already returns a `batchId` and item/job metadata, while per-document logs include `jobId`, `documentId`, and `ingestVersion`. The runner will persist this mapping immediately in `batch-result.json` and use it to filter log records and storage checks.

No new production-wide tracing identifier is required for P0. If log interleaving proves ambiguous, a benchmark-only experiment identifier may be added later, but batch/job identity remains authoritative for ingestion artifacts.

### Calculate throughput only from wall-clock batch duration

The primary denominator is batch submission to the last terminal job, using backend timestamps and runner timestamps as cross-checks. `embeddingDurationMs` is the sum of concurrently executed batch work and MUST remain an auxiliary work metric; it cannot be used as a throughput denominator or subtracted naively from total wall time.

Per-document duration and queue wait distributions are calculated from exported job timestamps. Batch total duration, success counts, and attempt counts are cross-checked against the existing batch summary log. A mismatch invalidates the round rather than selecting whichever value looks better.

### Make correctness a prerequisite for performance inclusion

Each measured round produces `correctness.json`. The validator checks terminal job counts, attempts, source ready versions, expected chunk counts, PgVector identity uniqueness, visibility/version invariants, and Elasticsearch parity when enabled. A failed gate preserves all raw evidence but marks the round excluded from group aggregates.

Storage validation runs directly against explicitly supplied benchmark MySQL/PgVector resources and the benchmark Elasticsearch REST endpoint. Secrets are read from environment variables and recursively redacted from manifests and errors. Direct validation is chosen over new backend APIs because it verifies persisted state independently of application response shaping.

### Fail closed for cleanup

Cleanup is a separate command and is never an implicit side effect of report generation. It requires the benchmark Spring profile, explicit database/table/index names, and an acknowledgment flag. Resource names MUST contain the configured benchmark marker and MUST NOT equal known default/production names such as `handbook` or `smartticket-rag-chunks`.

The cleanup command deletes only the run's known documents, jobs, versioned vector rows, benchmark index data, generated run files, and optionally the dedicated benchmark table/index when explicitly requested. It prints resolved targets before mutation and refuses unresolved variables, broad paths, missing markers, or non-benchmark endpoints.

### Preserve raw artifacts and make derived reports reproducible

Every round writes atomically to `benchmark/results/ingestion-<date>/<group>-r<round>/`: manifest, batch response, jobs export, log summary, resources, correctness result, and backend log reference. Group and suite reports contain source artifact paths and calculation inputs.

The renderer reports medians for batch time/throughput, per-document P50/P95 where sample size is adequate, resource peaks, speedup, duration reduction, and coefficient of variation. With only five batch rounds it MUST NOT publish a batch P95. If coefficient of variation exceeds the protocol threshold, the report marks the group unstable and recommends additional rounds instead of emitting a resume candidate.

### Separate Mock tuning from real-provider confirmation

The complete parameter matrix runs against deterministic Mock embedding. Real-provider mode is restricted to R0/R1/R2 confirmation groups and records provider/model, time window, request/batch counts, errors, retries, and declared cost inputs. Report templates visibly label the source mode.

Mock results may support relative mechanism analysis, but their absolute chunks/s values cannot be emitted as real-provider resume claims. This distinction is enforced in report eligibility logic rather than left to manual wording.

## Risks / Trade-offs

- [Synthetic corpus does not represent every real document] → Use it for controlled throughput attribution, add format smoke coverage, and confirm headline configurations on a smaller real-provider corpus.
- [Fixed per-batch Mock delay favors larger embedding batches] → Treat Mock EB sweeps as tuning evidence only and require real-provider confirmation for the final EB recommendation.
- [Backend restart and Windows process handling are fragile] → Track the exact spawned PID, require readiness checks, capture startup logs, and never kill unrelated Java processes.
- [Direct database validation introduces benchmark dependencies and secret handling] → Keep drivers in benchmark-only requirements, read credentials from environment, redact recursively, and prohibit production resource names.
- [Repeated writes and cleanup change database cache state] → Pre-create schema, run an unmeasured warm-up, use fresh run documents, record execution order, and randomize measured group order.
- [Batch summary is held in application memory] → Persist the API batch/job mapping immediately and reconstruct terminal metrics from job exports if the summary log is unavailable; mark the missing cross-check in the report.
- [Five batch rounds are insufficient for tail percentiles] → Use median/range/CV at batch level and calculate per-document P95 only from the larger document sample.
- [Dirty worktrees weaken reproducibility] → Record dirty status and changed paths; allow exploratory runs but make formal resume eligibility configurable to require a clean commit.

## Migration Plan

1. Add the deterministic corpus generator, manifests, and matrix schema with unit tests.
2. Add the ingestion API runner and terminal-job export without cleanup or formal reporting.
3. Add log aggregation and correctness validation using a tiny smoke corpus.
4. Add safe cleanup guards and verify they refuse production-like targets.
5. Add group/suite report rendering and resume eligibility rules.
6. Run the full benchmark-tool test suite and one non-formal A0/A4 smoke in the isolated benchmark profile.
7. Execute the formal matrix in a separate operational step and publish `docs/ingestion-benchmark-report.md` only after evidence review.

Rollback consists of removing or ignoring benchmark-only scripts and generated isolated resources. No production schema or API rollback is required.

## Open Questions

- Whether formal real-provider confirmation will use the current DashScope embedding model or another explicitly configured provider depends on available quota at execution time.
- PgVector validation driver choice (`psycopg` binary package versus an installed command-line client) will be finalized during implementation based on the bundled Python environment; the artifact and safety contracts are unchanged.
- PDF/DOCX smoke fixtures may be generated from deterministic source text or checked in as small binary fixtures; visual fidelity is irrelevant, but parser reproducibility and licensing must be preserved.
