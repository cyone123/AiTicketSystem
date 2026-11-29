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
