## 1. Dependency and Configuration Setup

- [x] 1.1 Verify and normalize LangChain4j dependency versions used by RAG, Elasticsearch, PgVector, and reranking modules
- [x] 1.2 Add Elasticsearch client/runtime configuration properties for endpoint, credentials, index name, timeout, and enabled flag
- [x] 1.3 Add hybrid retrieval configuration properties for vector top-k, BM25 top-k, final context count, rerank enabled flag, and failure behavior
- [x] 1.4 Move reranker provider credentials and thresholds out of source code into configuration

## 2. Elasticsearch Chunk Indexing

- [x] 2.1 Define the Elasticsearch chunk document model with text and source metadata fields
- [x] 2.2 Implement an Elasticsearch chunk index service for index creation, bulk upsert, search, and delete-by-source-document operations
- [x] 2.3 Configure BM25 mapping and analyzer settings for Chinese knowledge-base text where supported by the deployment environment
- [x] 2.4 Add unit tests for chunk document ID generation, metadata mapping, and delete-by-source-document behavior

## 3. Document Ingestion Synchronization

- [x] 3.1 Refactor document preprocessing so the quality-filtered chunk list is available to both PgVector and Elasticsearch writes
- [x] 3.2 Extend document ingestion to delete old PgVector embeddings and Elasticsearch chunk documents before re-ingestion
- [x] 3.3 Extend document ingestion to write refreshed chunks to both PgVector and Elasticsearch before marking the source document ready
- [x] 3.4 Extend document deletion to remove both PgVector embeddings and Elasticsearch chunk documents
- [x] 3.5 Add tests covering successful dual-write, re-ingestion replacement, deletion cleanup, and Elasticsearch indexing failure

## 4. Hybrid Retrieval Pipeline

- [x] 4.1 Rename or qualify the existing vector retriever bean so it can coexist with a BM25 retriever bean
- [x] 4.2 Implement an Elasticsearch BM25 `ContentRetriever` that returns LangChain4j content with preserved chunk metadata
- [x] 4.3 Update the knowledge-base query router to return both vector and BM25 retrievers after the existing route check accepts a query
- [x] 4.4 Add RRF-style content aggregation using LangChain4j's default aggregator or a local tested aggregator if the active API requires it
- [x] 4.5 Enable optional reranking after fusion and before context injection
- [x] 4.6 Ensure Elasticsearch search and reranker failures follow the configured degrade-or-fail behavior

## 5. Observability and Safety

- [x] 5.1 Add structured logs for route decision, vector hit count, BM25 hit count, fused candidate count, final chunk IDs, and rerank scores when available
- [x] 5.2 Ensure logs never print API keys, passwords, full prompt payloads, or full retrieved document bodies
- [x] 5.3 Add startup validation or warnings for missing Elasticsearch and reranker configuration when related features are enabled

## 6. Verification and Migration

- [x] 6.1 Add focused unit tests for RRF ordering and duplicate chunk de-duplication
- [x] 6.2 Add integration-style tests or test doubles for hybrid retrieval with vector-only, BM25-only, and combined hits
- [x] 6.3 Run backend test suite with `mvn test` once Maven is available locally
- [x] 6.4 Document the deployment steps for creating the Elasticsearch index and re-ingesting existing ready source documents
- [x] 6.5 Document rollback steps for disabling BM25 retrieval and reranking while preserving PgVector behavior
