## Context

The backend currently builds local knowledge-base RAG in `RagConfiguration`. It uses PgVector through `EmbeddingStoreContentRetriever`, an LLM-based route check for the student handbook knowledge base, `CompressingQueryTransformer`, and a custom `ContentInjector`. Document ingestion already performs text cleaning, chunking, deduplication, metadata enrichment, embedding generation, and PgVector writes.

This design adds lexical retrieval without replacing the current vector store. Elasticsearch is introduced as the BM25 index for chunk text and metadata, while PgVector remains the vector index. The chat orchestration, memory handling, streaming response, retry, circuit breaker, and model fallback logic remain unchanged.

## Goals / Non-Goals

**Goals:**

- Retrieve local knowledge-base chunks from both PgVector semantic search and Elasticsearch BM25 search.
- Fuse vector and BM25 candidates using reciprocal rank fusion before context injection.
- Rerank fused candidates so only the strongest chunks are injected into the final prompt.
- Keep PgVector and Elasticsearch synchronized for document ingestion, re-ingestion, and deletion.
- Make retrieval parameters configurable and observable.
- Preserve the existing `/chat` streaming API contract and model fallback behavior.

**Non-Goals:**

- Replace PgVector with Elasticsearch vector search.
- Change frontend chat streaming behavior.
- Add a new document management UI.
- Implement web-search hybrid retrieval; this change only targets local knowledge-base RAG.
- Build an offline or in-process BM25 engine.

## Decisions

### Use Elasticsearch as the lexical index

Elasticsearch will store each processed chunk as one document containing text plus metadata such as `source_doc_id`, `title`, `storage_name`, `chunk_index`, `total_chunks`, `file_type`, and `created_at`. BM25 retrieval will query this index and convert hits into LangChain4j `Content` instances compatible with the existing RAG pipeline.

Alternatives considered:
- In-process Lucene: avoids an external service, but adds index storage, locking, rebuild, backup, and deployment complexity to the application.
- Single-store Elasticsearch hybrid search: simplifies storage later, but would force migration away from the existing PgVector setup now.

### Keep vector retrieval on PgVector

The current PgVector ingestion and `EmbeddingStoreContentRetriever` stay in place. Vector retrieval remains the semantic recall path, especially for paraphrases and user questions that do not share exact keywords with source chunks.

Alternatives considered:
- Move vectors into Elasticsearch immediately. This increases migration risk and provides little short-term value because PgVector already works in the project.

### Use the LangChain4j RAG extension points

The implementation will register separate retrievers for vector and BM25 retrieval. The knowledge-base `QueryRouter` will return both retrievers after the existing route check determines that the question belongs to the local knowledge base. The `DefaultRetrievalAugmentor` will use a `ContentAggregator` to merge duplicate and competing candidates.

LangChain4j's default aggregation behavior is suitable for RRF-style fusion. If the active dependency version does not expose the needed RRF behavior cleanly, the project will add a small local `ContentAggregator` implementation for deterministic RRF and tests.

### Rerank after fusion, before injection

Reranking will run on the fused candidate set. The reranker should be configurable, with Cohere rerank as the first supported provider because the project already has a commented `ReRankingContentAggregator` example and a `langchain4j-cohere` dependency. Provider credentials and thresholds must come from configuration rather than hardcoded source values.

The initial target parameters should favor recall before reranking:
- vector top-k: 8
- BM25 top-k: 8
- final injected chunks: 3 to 5
- rerank minimum score: configurable, initially disabled or conservative until measured

### Synchronize indexes inside the ingestion boundary

`DocumentPreprocessingService` should produce one canonical list of quality chunks with metadata. The ingestion flow will write those chunks to both PgVector and Elasticsearch. Existing re-ingestion already deletes old PgVector embeddings by `source_doc_id`; the same operation must delete Elasticsearch documents for the same source document before writing the refreshed chunks.

If Elasticsearch indexing fails after PgVector writes, ingestion should surface a failure and mark the document as not ready rather than silently creating inconsistent search results. A later implementation can add retry or outbox-style recovery if needed.

### Add retrieval observability

The backend should log non-secret retrieval diagnostics: query text or a safe truncated form, route decision, per-retriever hit counts, fused candidate count, final injected chunk identifiers, and reranker scores when available. Logs must not print API keys, database passwords, or full prompt payloads.

## Risks / Trade-offs

- Elasticsearch unavailable during ingestion -> document cannot become fully searchable. Mitigation: fail ingestion visibly, keep document status non-ready, and allow manual re-ingestion.
- Elasticsearch unavailable during chat -> local RAG loses BM25 recall. Mitigation: decide during implementation whether to fail closed or degrade to vector-only; vector-only degradation is preferred if it can be logged clearly.
- LangChain4j dependency versions are currently mixed. Mitigation: normalize versions or verify API compatibility before implementation.
- Reranking adds latency and an external model dependency. Mitigation: rerank only a bounded candidate set and make reranking configurable.
- BM25 analyzer quality for Chinese text can materially affect recall. Mitigation: start with an Elasticsearch-compatible Chinese analyzer configuration when available; otherwise document the limitation and keep vector retrieval as a semantic backstop.

## Migration Plan

1. Add Elasticsearch runtime configuration and create the target chunk index.
2. Deploy backend code with dual-write ingestion and hybrid retrieval disabled or vector-only compatible by configuration.
3. Re-ingest existing documents so Elasticsearch receives chunk documents for all ready source documents.
4. Enable BM25 retrieval and RRF fusion.
5. Enable reranking after baseline retrieval logs look healthy.

Rollback:
- Disable BM25 and reranking configuration to return to vector-only retrieval.
- Keep PgVector data untouched.
- Elasticsearch index can be retained for later retry or deleted if the rollout is abandoned.

## Open Questions

- Which Elasticsearch version and Chinese analyzer plugin will be available in the deployment environment?
- Should chat degrade to vector-only when Elasticsearch search fails, or fail the RAG request visibly?
- Which reranker provider should be used in production if Cohere credentials are not available or should be avoided?
