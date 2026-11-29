# MinerU PDF parsing

## Deployment

The backend supports an existing self-hosted **MinerU 4.1 Tasks API**. This repository does not deploy MinerU or add a Python worker. PDF parsing is opt-in; all other file formats use the original pipeline.

1. Apply `backend/src/main/resources/sql/mineru-pdf-parsing.sql` once to the backend MySQL database **before deploying this backend**, even when MinerU is disabled. MyBatis selects the new nullable job columns.
2. For an existing ES index, send `PUT /<configured-index>/_mapping` with the JSON body in `backend/src/main/resources/elasticsearch/mineru-structure-mapping.json`. New indexes include the mapping automatically. No existing vectors/documents need rebuilding.
3. Deploy with parsing disabled, then add the `mineru` Spring profile alongside your normal profile and configure environment variables:

```powershell
$env:MINERU_ENABLED = 'true'
$env:MINERU_BASE_URL = 'http://your-mineru-host:8000' # optional reverse proxy prefix, no /v1 suffix
$env:MINERU_SERVICE_VERSION = '4.1.0-deployment-1'
# MINERU_API_KEY: supply through your deployment secret store if required.
# Example: SPRING_PROFILES_ACTIVE=your-normal-profile,mineru
```

All settings live under `rag.parsing.mineru`; the optional profile maps them to `MINERU_*` environment variables. Without that profile, configure Spring properties directly. Defaults: disabled, standard tier, auto OCR, all pages, polling every 2000ms, 10000ms connection timeout, 120000ms HTTP request timeout and 1800000ms wait budget per ingestion attempt. The existing ingestion retry count remains authoritative. The wait budget includes queuing; a transfer already started may finish within its separate HTTP timeout.

`MINERU_ARTIFACT_ROOT` defaults to `<spring.servlet.multipart.location>/parsing-artifacts`. Preserve this directory across restarts. Multiple backend instances must share both source files and parsing artifacts. Change `service-version` whenever model weights, MinerU runtime or deployment behavior changes to invalidate reuse. It is a deployment identity, not a server version negotiation mechanism.

MinerU must expose `POST /v1/tasks`, `PUT` upload URLs, `GET /v1/tasks/{id}` and result downloads. Configure authentication and gateways consistently with its OpenAPI contract. The adapter accepts a complete `docvortex.middle` / `schema_version=2.0` result package with `markdown.md`, `middle_json.json`, `structured_content.json` and referenced local images. Partial page-range results are rejected; leave page-range empty for production ingestion.

Contract references (checked during implementation):
- https://opendatalab.github.io/MinerU/usage/tasks/
- https://opendatalab.github.io/MinerU/reference/output_files/
- https://github.com/opendatalab/MinerU/blob/master/docs/next/middle-json/current-medium.md

## Recovery and data flow

Java creates one Tasks request per PDF, saves task/file IDs using the ingestion lease fence, uploads bytes only when requested, polls and downloads the per-file result. Service credentials are attached only to same-origin requests; GET redirects reevaluate origin. PUT/POST redirects are rejected rather than replayed. Remote error bodies and signed URLs are not included in transport errors.

On takeover/retry, Java resumes saved IDs. A missing/expired task is recreated; a failed task clears its receipt and lets the business retry lifecycle schedule the next creation. A completed result with an expired signed URL is queried again on the next ingestion attempt. An expired/missing result clears its task receipt. An uncertain POST outcome is not retried inside the same call: without a receipt, a later ingestion retry may create a duplicate remote task. The service provides no durable client idempotency key or task listing to recover that gap.

Results are stored under `<root>/<documentId>/<fingerprint>/attempt-<uuid>/`. The fingerprint includes source SHA-256, service base/version, tier/OCR/page options and adapter revision. Each attempt has a separate directory. Only a complete, schema/asset-validated package is published via a fenced DB reference; abandoned/late attempts cannot overwrite a successor's files. Matching successful artifacts from the same or a prior ingestion job are reused after embedding/indexing failures. No cross-document reuse is performed.

Polling checks lease ownership independently of throttled progress writes. Lease loss stops local work without canceling the remote task. Java still controls ready-version publication; parsing artifacts do not make half-ingested documents retrievable. Document deletion attempts to remove its parsing directory; failures produce a warning.

PDF chunks preserve headings, reading order, one-based source pages, tables, links, code, formula text and existing image descriptions. Body text targets 800 characters with 100-character overlap within sections. Tables repeat headers and split long rows into labeled cell fragments. Code/formula bodies over 5000 characters have continuation markers. These sizes exclude heading/caption context. Pure images are retained as artifacts but are not independently embedded. Repeated text on different pages keeps its distinct source. Empty textual output fails ingestion.

Structural metadata is stored in both PgVector and ES: `heading_path`, `page_start`, `page_end`, `source_block_ids`, `content_type`, `parser_version`, `asset_refs`. Unknown pages are omitted; the existing ES compatibility conversion represents absent metadata as empty strings. Frontend citations are not changed.

## Artifact maintenance

Install PyMySQL for the optional cleanup utility. Set `MYSQL_HOST`, `MYSQL_PORT` (default 3306), `MYSQL_USER`, `MYSQL_PASSWORD`, `MYSQL_DATABASE` without putting passwords on the command line. It queries referenced paths and active document jobs; it never removes database rows or source files.

```powershell
python benchmark/ingestion/mineru_artifact_cleanup.py --root 'D:\your-persistent-upload-dir\parsing-artifacts'
```

Default behavior is preview only, with a 24-hour minimum age. It excludes all referenced attempt directories and documents with active jobs. During a maintenance window with ingestion workers stopped, repeat with `--delete` to remove the printed unreferenced directories. Stopping workers prevents a query/delete race with new jobs. Completed referenced artifacts have no automatic TTL.

## Validation and acceptance

Automated Java tests use a local HTTP server, fixed schema samples and mocked lease updates; they require no MinerU, model credentials or databases:

```powershell
# backend/
mvn test '-Dtest=Mineru*Test,Structural*Test'
mvn test
```

The synthetic PDF corpus is `benchmark/ingestion/corpus/mineru-pdf-acceptance/`; `acceptance.json` provides known answers, source pages and a multicolumn reading-order check. Ordinary, image-only scanned, two-column and two-page table PDFs are included. They contain no private data. To reproduce on Windows, install ReportLab and Pillow and run `python benchmark/ingestion/generate_mineru_corpus.py`. The scan uses Windows Arial fonts. PDFs were rendered and visually checked; this does **not** validate MinerU output.

Real-service acceptance is **pending** because no service endpoint/credentials were supplied. Run the following in an isolated test knowledge base with the real embedding configuration:

1. Keep model, prompt, retrieval/reranking configuration and source PDF hashes fixed. Ingest once with PDFBox and once with MinerU into separate test knowledge bases, routing each evaluation explicitly to that knowledge base. The image-only scan may fail or produce empty text on the PDFBox baseline; record that outcome instead of treating it as a performance sample.
2. Collect existing ingestion summary logs (`parsingDurationMs`, `ingestionDurationMs`, `chunkCount`) and task outcomes. Report first parse separately from artifact-cache hits; do not mix them in timing comparisons.
3. Inspect actual normalized blocks/chunks for all expected text, reading order, complete table values, heading paths, page ranges and source block IDs. In particular P23 must retain response 240 on page 2. Check the same metadata through vector and BM25 retrieval.
4. Ask each question in `acceptance.json` through the existing online/evaluation pipeline with the same model and prompt. Check the final answer and retrieved evidence against the recorded expected value/page. Supplement these English synthetic samples with representative Chinese enterprise PDFs before production enablement.
5. Exercise service interruption, backend restart and indexing retry. Ensure recorded remote tasks/artifacts are resumed/reused, and a previously ready version remains retrievable until the new version succeeds.

Record a comparison table: file/hash, parser/service version, cache hit, result, parsing/total milliseconds, chunk count, key-text/table/page checks and answer/evidence result. Small synthetic fixtures establish correctness, not production throughput. No performance or quality gain is claimed by the implementation itself.

Rollback: set parsing enabled to false (or remove the profile) for subsequent attempts. Published indexes remain available. Leave additive database columns and ES mappings in place. Existing documents are not automatically reingested.
