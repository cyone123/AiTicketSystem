# Hybrid RAG Retrieval Deployment

## Enable Elasticsearch BM25 Retrieval

1. Start an Elasticsearch-compatible service reachable by the backend.
2. Configure `rag.elasticsearch` in `backend/src/main/resources/application.yaml` or external environment-specific configuration:
   - `enabled: true`
   - `base-url`
   - `username` and `password` when authentication is enabled
   - `index-name`
   - `analyzer`, using a Chinese analyzer such as `ik_max_word` only when that plugin is installed
3. Start the backend. The application creates the configured chunk index on first ingestion or search when it does not already exist.
4. Re-ingest existing ready source documents through the document ingestion endpoint so each chunk is written to both PgVector and Elasticsearch.
5. Check logs for route decisions, vector/BM25 hit counts, fused candidate counts, and selected chunk ids.

## Enable Reranking

1. Configure `rag.reranker.enabled: true`.
2. Set `rag.reranker.provider: cohere`.
3. Provide `rag.reranker.api-key` through an environment variable or external configuration.
4. Set `rag.hybrid.fusion-candidate-max-results` for the RRF candidate pool (default `12`) and
   `rag.hybrid.final-max-results` for the final injected context (default `5`). The candidate pool
   must be greater than or equal to the final result limit.
5. Tune the candidate pool, final result limit, and `rag.reranker.min-score` after observing retrieval quality and latency.

The reranker only receives the RRF candidate pool. If reranking is disabled or fails in `DEGRADE`
mode, the first `final-max-results` RRF candidates are injected directly.

## Rollback

1. Set `rag.reranker.enabled: false` to disable external reranking while keeping RRF fusion.
2. Set `rag.elasticsearch.enabled: false` to return local RAG to vector-only behavior.
3. Leave PgVector data untouched.
4. Keep or delete the Elasticsearch index depending on whether a later retry is planned.
