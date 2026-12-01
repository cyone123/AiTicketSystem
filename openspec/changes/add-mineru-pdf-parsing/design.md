## Context

Use the user-approved PDF-only plan. MinerU is an existing external service, accessed through the 4.1 Tasks contract. Java owns durable jobs, fencing, retries, indexing and publication. Original files are local, so upload bytes rather than sending filesystem paths.

## Decisions

- Default disabled; standard tier, auto OCR, 2s polling, 10s connect / 120s request / 30m wait limits.
- Persist config fingerprint, task/file IDs, parse start time and artifact path using the active job lease fence.
- Keep attempt-specific artifact directories. Publish only a fully validated directory through a fenced database reference. A stale attempt cannot overwrite a successor's files.
- Resume recorded tasks and reuse completed artifacts across indexing retries. New jobs may reuse the same document/config/content artifact through prior job references. Do not cancel on lease loss.
- Normalize structured content into ordered typed blocks, one-based page numbers and stable IDs. Keep raw JSON, Markdown and assets.
- Chunk by section, target 800 characters and 100-character text overlap. Keep tables separate, split by row with repeated headers; split oversized cells with labels. Preserve code/formula up to 5000 characters.
- Carry structural metadata through both vector and BM25 stores. Keep existing ready-version filtering.
- Do not silently fall back to PDFBox when MinerU is enabled. Legacy formats keep their current path.

## Rollout and limitations

Apply additive SQL and ES mappings before deployment, then enable on samples. Local artifact directories share the original-file deployment constraints. Service version/config changes invalidate reuse. Real service quality/performance acceptance requires an endpoint and representative PDFs, not supplied yet.

## Official API extension

Configuration selects self-hosted (legacy default) or official precision API v4. Both implement typed receipt/file-state operations and share bounded HTTP transport. Official mode uses one local PDF per upload batch and saves batch/data IDs, upload URL and acknowledgement flag with the same lease fence. Upload URLs are cleared after confirmed PUTs and excluded from entity string rendering. An additive migration supplies these fields for both providers.

The official content-list adapter handles raw `full.md`, `*_content_list.json` and assets separately from the self-hosted Middle JSON parser, then reuses structural chunking and indexes. Provider/model/options enter the official fingerprint; existing self-hosted fingerprints are preserved. Online model, language, OCR, formula and table settings are configured explicitly. API Token is required; no public URL exposure, callbacks or Agent API are introduced. Mock protocol and Spring wiring tests cover both selections; live-account acceptance remains pending.
