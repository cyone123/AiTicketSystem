## ADDED Requirements

### Requirement: Opt-in remote PDF parsing
The backend SHALL use MinerU 4.1 Tasks for PDF parsing when enabled, uploading local bytes and downloading default artifacts; other formats SHALL retain the existing pipeline.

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
The backend SHALL preserve reading order, section titles, tables, code, formulas and source locations in PDF chunks and both retrieval stores.

#### Scenario: Long table
- **WHEN** a table exceeds the chunk target
- **THEN** chunks retain every cell and repeat header context

#### Scenario: No usable content
- **WHEN** a parsed PDF has no textual chunks
- **THEN** ingestion fails without publishing an empty ready version
