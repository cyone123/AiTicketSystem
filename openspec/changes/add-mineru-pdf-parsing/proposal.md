## Why

PDFBox extracts plain text without OCR or document structure. Complex PDFs need a separately operated MinerU parser while preserving Java's durable ingestion lifecycle.

## What Changes

- Add an opt-in MinerU 4.1 Tasks client, durable task receipts and local parsing artifacts.
- Chunk PDF semantic blocks with headings, tables and source locations preserved.
- Keep existing embedding, indexing, lease and version-publishing behavior.
- Add protocol, recovery, chunking tests and rollout documentation.
- Support the official precision API v4 as an alternative adapter with configurable provider selection.

## Capabilities

### New Capabilities
- `mineru-pdf-parsing`: Remote PDF parsing, recoverable artifacts and structural chunking.

### Modified Capabilities

None.

## Impact

Backend ingestion and Elasticsearch metadata; additive MySQL columns and ES mappings. No frontend changes, Python worker or MinerU deployment.
