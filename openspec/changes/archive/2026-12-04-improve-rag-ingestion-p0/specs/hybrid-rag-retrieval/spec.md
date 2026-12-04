## MODIFIED Requirements

### Requirement: Document ingestion synchronizes vector and BM25 indexes
The system SHALL keep PgVector and Elasticsearch indexes synchronized for local knowledge-base documents while preserving the last ready document version during failed re-ingestion.

#### Scenario: New document ingestion writes both indexes
- **WHEN** a source document is successfully cleaned, chunked, deduplicated, and quality-filtered
- **THEN** the system writes the resulting chunks to PgVector and Elasticsearch with matching source document metadata
- **AND** the document becomes ready only after all required index writes succeed

#### Scenario: Re-ingestion stages replacement chunks
- **WHEN** a source document is re-ingested
- **THEN** the system writes refreshed chunks with a new ingestion version or equivalent staged metadata before publishing that version as ready
- **AND** the previous ready chunks remain searchable until the new version is fully written

#### Scenario: Failed re-ingestion preserves previous ready chunks
- **WHEN** a source document re-ingestion fails after a previous ready version exists
- **THEN** the system does not delete or hide the previous ready chunks
- **AND** local RAG retrieval can continue using the previous ready version

#### Scenario: Successful re-ingestion retires old chunks
- **WHEN** a staged re-ingestion version is successfully published as ready
- **THEN** the system removes or schedules cleanup for older PgVector embeddings and Elasticsearch documents for that source document

#### Scenario: Document deletion removes searchable chunks
- **WHEN** a source document is deleted from the knowledge base
- **THEN** the system removes all searchable PgVector embeddings and Elasticsearch documents associated with that source document
