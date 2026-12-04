# hybrid-rag-retrieval Specification

## Purpose
Define knowledge-base-scoped retrieval, candidate ranking, and version visibility for local RAG.

## Requirements
### Requirement: Local RAG uses hybrid retrieval
The system SHALL query the Elasticsearch kNN and/or BM25 retrievers selected by the configured retrieval strategy, scoped to the enabled knowledge bases selected by routing.

#### Scenario: Hybrid strategy queries both retrievers
- **WHEN** a question is routed to one or more local knowledge bases under a hybrid strategy
- **THEN** the pipeline queries kNN and BM25 against the same Elasticsearch chunk index, scoped to those knowledge bases

#### Scenario: Single-channel strategy queries one retriever
- **WHEN** local retrieval uses `VECTOR_ONLY` or `BM25_ONLY`
- **THEN** the pipeline queries only the configured retrieval channel

#### Scenario: Non-knowledge-base question skips local retrieval
- **WHEN** a user asks a question that the local knowledge-base router rejects
- **THEN** the retrieval pipeline returns no local knowledge-base retrievers

### Requirement: Retrieval candidates are fused before injection
The system SHALL fuse candidates from vector retrieval and BM25 retrieval before injecting context into the chat prompt.

#### Scenario: Candidates from multiple retrievers are combined
- **WHEN** vector retrieval and BM25 retrieval both return candidate chunks
- **THEN** the system produces a single fused candidate list for downstream reranking or injection

#### Scenario: Duplicate chunks are de-duplicated
- **WHEN** the same chunk is returned by both vector retrieval and BM25 retrieval
- **THEN** the fused candidate list contains that chunk only once

#### Scenario: Fused ranking uses reciprocal rank signals
- **WHEN** a chunk ranks highly in either retrieval result list
- **THEN** the fusion step increases that chunk's chance of appearing near the top of the fused candidate list

### Requirement: Fused candidates are reranked
The system SHALL rerank the fused candidate list before final context injection when reranking is enabled.

#### Scenario: Reranking selects final context chunks
- **WHEN** reranking is enabled and fused candidates are available
- **THEN** the system scores the fused candidates and injects only the configured number of highest-ranked chunks

#### Scenario: Reranking can be disabled
- **WHEN** reranking is disabled by configuration
- **THEN** the system injects context from the fused candidate list without calling an external reranker

### Requirement: Document ingestion publishes one searchable version
The system SHALL write the text, embedding, and metadata for each chunk to the same Elasticsearch index. Both retrievers SHALL expose only chunks matching the source document's published `ready_ingest_version` in MySQL.

#### Scenario: Publish a new version
- **WHEN** all Elasticsearch Bulk items succeed and the index refresh completes
- **THEN** the current fenced attempt publishes the new ready version and the worker attempts to clean the preceding version

#### Scenario: Re-ingestion fails
- **WHEN** the replacement attempt fails
- **THEN** the preceding ready version remains available and the worker attempts to clean the failed attempt’s staged chunks

#### Scenario: Document deletion removes searchable chunks
- **WHEN** a source document is deleted from the knowledge base
- **THEN** the system removes its chunks across all ingest versions

### Requirement: Hybrid retrieval is configurable and observable
The system SHALL expose configuration for hybrid retrieval parameters and log retrieval diagnostics without leaking secrets.

#### Scenario: Retrieval parameters come from configuration
- **WHEN** the backend starts
- **THEN** vector top-k, BM25 top-k, final context count, Elasticsearch index settings, and reranker settings are loaded from configuration

#### Scenario: Retrieval diagnostics are logged
- **WHEN** a local RAG retrieval runs
- **THEN** the system logs route decision, per-retriever hit counts, fused candidate count, and final selected chunk identifiers without logging API keys or passwords

### Requirement: Hybrid retrieval handles dependency failures safely
The system SHALL handle Elasticsearch and reranker failures in a predictable way.

#### Scenario: Elasticsearch indexing fails
- **WHEN** Elasticsearch indexing fails during document ingestion
- **THEN** the system does not publish the failed attempt as the ready version

#### Scenario: Elasticsearch search fails during chat
- **WHEN** Elasticsearch search fails during a local RAG chat request
- **THEN** the affected search reports a retrieval failure through the existing error handling. Both retrieval channels depend on Elasticsearch

#### Scenario: Reranker fails during chat
- **WHEN** reranking is enabled but the reranker call fails
- **THEN** the system either falls back to fused ranking or returns a clear retrieval failure according to configuration

