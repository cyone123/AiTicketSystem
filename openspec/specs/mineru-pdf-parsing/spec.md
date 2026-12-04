# mineru-pdf-parsing Specification

## Purpose

Define the selectable MinerU providers, fenced task recovery, and structural PDF chunking.

## Requirements

### Requirement: Opt-in remote PDF parsing
The backend SHALL use MinerU 4.1 Tasks for PDF parsing when enabled with provider `self-hosted`, uploading local bytes and downloading default artifacts; other formats SHALL retain the existing pipeline.

#### Scenario: Parser disabled
- **WHEN** MinerU parsing is disabled
- **THEN** PDF ingestion uses PDFBox

#### Scenario: Enabled parser fails
- **WHEN** MinerU returns an error or times out
- **THEN** ingestion follows its existing failure/retry lifecycle without silent parser substitution

### Requirement: Fenced recoverable parsing
The backend SHALL persist remote receipts and completed artifact references with the active lease fence, resume existing tasks, reuse matching completed artifacts, and stop work on lease loss.

#### Scenario: Indexing retry
- **WHEN** indexing fails after parsing completed
- **THEN** the next attempt reuses the completed artifacts

#### Scenario: Stale completion
- **WHEN** an old lease holder downloads a result after takeover
- **THEN** it cannot publish the artifact reference or ready document version

### Requirement: Structure-preserving chunks
The backend SHALL preserve reading order, section titles, tables, code, formulas and source locations in PDF chunks stored in the Elasticsearch index and returned by both retrieval channels.

#### Scenario: Long table
- **WHEN** a table exceeds the chunk target
- **THEN** chunks retain every cell and repeat header context

#### Scenario: No usable content
- **WHEN** a parsed PDF has no textual chunks
- **THEN** ingestion fails without publishing an empty ready version

### Requirement: Selectable official precision API adapter
The backend SHALL allow selecting `self-hosted` (default) or `official` through configuration. Official mode SHALL use the documented v4 local-upload batch and batch-results APIs, normalize the official content-list output into structural blocks, and isolate task/artifact fingerprints by provider.

#### Scenario: Official receipt recovery
- **WHEN** an official batch has been created but upload has not completed before a restart
- **THEN** the fenced persisted batch ID, data ID and upload URL SHALL allow resuming without creating another batch

#### Scenario: Already uploaded file
- **WHEN** a successful signed PUT was durably recorded and the service still reports waiting-file
- **THEN** the backend SHALL poll without repeating that successful upload

#### Scenario: Official credentials and errors
- **WHEN** a signed storage URL is uploaded or downloaded
- **THEN** the API bearer token SHALL NOT be attached, including same-origin transfers
- **AND** nonzero business or authentication error envelopes SHALL fail without logging server messages or automatically repeating a POST

#### Scenario: Provider switch
- **WHEN** configuration switches to another provider
- **THEN** an existing remote task or artifact from the previous provider SHALL NOT be reused
