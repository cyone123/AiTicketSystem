# hybrid-rag-retrieval Specification

## Purpose
TBD - created by archiving change enhance-rag-hybrid-retrieval. Update Purpose after archive.
## Requirements
### Requirement: Local RAG uses hybrid retrieval
The system SHALL retrieve local knowledge-base context from both semantic vector search and Elasticsearch BM25 search when a user question is routed to the local knowledge base.

#### Scenario: Knowledge-base question retrieves from both indexes
- **WHEN** a user asks a question that the local knowledge-base router accepts
- **THEN** the retrieval pipeline queries both the PgVector retriever and the Elasticsearch BM25 retriever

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

### Requirement: Document ingestion synchronizes vector and BM25 indexes
The system SHALL keep PgVector and Elasticsearch indexes synchronized for local knowledge-base documents.

#### Scenario: New document ingestion writes both indexes
- **WHEN** a source document is successfully cleaned, chunked, deduplicated, and quality-filtered
- **THEN** the system writes the resulting chunks to PgVector and Elasticsearch with matching source document metadata

#### Scenario: Re-ingestion replaces old chunks
- **WHEN** a source document is re-ingested
- **THEN** the system removes existing PgVector embeddings and Elasticsearch documents for that source document before writing refreshed chunks

#### Scenario: Document deletion removes searchable chunks
- **WHEN** a source document is deleted from the knowledge base
- **THEN** the system removes both PgVector embeddings and Elasticsearch documents associated with that source document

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
- **THEN** the system does not mark the source document as ready

#### Scenario: Elasticsearch search fails during chat
- **WHEN** Elasticsearch search fails during a local RAG chat request
- **THEN** the system either degrades to vector-only retrieval or returns a clear retrieval failure according to configuration

#### Scenario: Reranker fails during chat
- **WHEN** reranking is enabled but the reranker call fails
- **THEN** the system either falls back to fused ranking or returns a clear retrieval failure according to configuration

