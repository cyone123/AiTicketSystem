-- Apply once before deploying the backend (including when MinerU is disabled).
ALTER TABLE document_ingest_job
    ADD COLUMN parse_fingerprint VARCHAR(64) NULL,
    ADD COLUMN parse_task_id VARCHAR(255) NULL,
    ADD COLUMN parse_file_id VARCHAR(255) NULL,
    ADD COLUMN parse_started_at DATETIME NULL,
    ADD COLUMN parse_artifact_path VARCHAR(1024) NULL,
    ADD INDEX idx_ingest_parse_reuse (document_id, parse_fingerprint);
