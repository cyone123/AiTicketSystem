-- Apply once after mineru-pdf-parsing.sql, before deploying this backend.
-- Signed URLs are internal recovery data; do not expose job entities through public APIs/logs.
ALTER TABLE document_ingest_job
    ADD COLUMN parse_upload_url TEXT NULL,
    ADD COLUMN parse_upload_completed TINYINT(1) NULL;
