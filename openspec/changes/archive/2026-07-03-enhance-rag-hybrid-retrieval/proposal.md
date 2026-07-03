## Why

Current local knowledge-base RAG relies on vector search only, with a small `maxResults` and a high similarity threshold. This can miss exact policy names, IDs, Chinese keyword phrases, and short factual snippets that BM25-style lexical retrieval handles better.

Introducing hybrid retrieval will improve answer grounding by combining semantic recall, keyword recall, reciprocal rank fusion, and a final reranking pass before context injection.

## What Changes

- Add Elasticsearch-backed BM25 retrieval for local knowledge-base chunks.
- Keep PgVector as the semantic vector retriever.
- Route knowledge-base queries to both vector and BM25 retrievers.
- Fuse multi-retriever results with reciprocal rank fusion before context injection.
- Add a reranking pass to select the most relevant chunks from the fused candidate set.
- Extend document ingestion and deletion so PgVector and Elasticsearch stay synchronized.
- Externalize hybrid retrieval and reranker settings such as top-k, thresholds, index name, and provider credentials.
- Add logging and tests for retrieval composition, fusion, reranking, and index synchronization.

## Capabilities

### New Capabilities

- `hybrid-rag-retrieval`: Local knowledge-base RAG can retrieve from both vector and BM25 indexes, fuse candidate chunks, rerank them, and inject the final context into chat responses.

### Modified Capabilities

- None.

## Impact

- Backend RAG configuration under `backend/src/main/java/com/smartticket/ai/config`.
- Backend document preprocessing and ingestion under `backend/src/main/java/com/smartticket/ai/preprocessor` and `backend/src/main/java/com/smartticket/ai/utils`.
- New Elasticsearch/OpenSearch dependency usage and runtime configuration.
- New or updated tests for RAG retrieval behavior and document-index synchronization.
- Operational dependency on an Elasticsearch-compatible service for BM25 retrieval.
