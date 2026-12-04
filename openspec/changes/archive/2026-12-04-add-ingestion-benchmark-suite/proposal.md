## Why

The ingestion pipeline has configurable worker concurrency, bounded embedding execution, independent embedding/vector/Elasticsearch batch sizes, and detailed per-document metrics, but it still lacks a reproducible experiment harness that can attribute performance gains to individual mechanisms. Without controlled corpora, automated correctness gates, and machine-readable result artifacts, any resume performance claim would be difficult to reproduce or defend.

## What Changes

- Add deterministic ingestion performance corpora for multi-document throughput, single-large-document concurrency, real-provider confirmation, and multi-format correctness smoke tests.
- Add an ingestion experiment runner that applies a declared parameter matrix, submits batch ingestion, waits for durable jobs to reach terminal states, and exports run artifacts.
- Add ingestion-specific log aggregation for batch-level wall-clock metrics and per-document phase/batch metrics, correlated by batch and job identifiers.
- Add correctness validation for successful job completion, ready-version publication, PgVector/Elasticsearch row counts, chunk identity uniqueness, and attempt counts.
- Add benchmark-only cleanup and isolation workflows that cannot target non-benchmark databases, vector tables, indexes, or files.
- Extend benchmark reporting to compare experiment groups, calculate throughput and relative gains, expose invalid/noisy runs, and emit evidence-backed resume candidate figures.
- Document and encode the frozen A0-A4 contribution matrix, concurrency/batch-size tuning matrices, Elasticsearch experiment, and real-provider confirmation protocol from `docs/ingestion-benchmark-plan.md`.

## Capabilities

### New Capabilities

- `ingestion-benchmark-suite`: Reproducible corpus generation, experiment orchestration, ingestion metric aggregation, correctness gating, safe cleanup, and evidence-backed reporting for the document indexing pipeline.

### Modified Capabilities

None. This change adds benchmark tooling and documentation without changing production ingestion requirements or controller contracts.

## Impact

- New benchmark code and tests under `benchmark/ingestion/`, `benchmark/tools/`, and `benchmark/tests/`.
- New raw and rendered ingestion result conventions under `benchmark/results/` and `docs/ingestion-benchmark-report.md`.
- Benchmark profile configuration and runner environment handling for ingestion parameters; executor-backed parameters still require backend restart between groups.
- Read-only access to ingestion job/source-document state and isolated PgVector/Elasticsearch benchmark data for validation.
- Benchmark-only destructive cleanup guarded by explicit resource-name and profile checks.
- No production API breaking changes and no automatic modification of `resume.md`; resume updates remain a separate evidence-review step after formal runs complete.
