CREATE TABLE IF NOT EXISTS document_ingest_job (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    document_id BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    phase VARCHAR(64) NOT NULL,
    attempt_count INT NOT NULL DEFAULT 0,
    progress_current INT NOT NULL DEFAULT 0,
    progress_total INT NOT NULL DEFAULT 0,
    ingest_version VARCHAR(64) NOT NULL,
    lease_owner VARCHAR(128) NULL,
    lease_token VARCHAR(64) NULL,
    lease_until DATETIME NULL,
    error_message VARCHAR(1000) NULL,
    active_flag TINYINT NULL DEFAULT 1,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at DATETIME NULL,
    finished_at DATETIME NULL,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_document_ingest_active (document_id, active_flag),
    KEY idx_document_ingest_claim (active_flag, status, lease_until, create_time),
    KEY idx_document_ingest_document (document_id),
    KEY idx_document_ingest_version (ingest_version)
);

ALTER TABLE source_document
    ADD COLUMN current_ingest_job_id BIGINT NULL,
    ADD COLUMN ready_ingest_version VARCHAR(64) NULL,
    ADD COLUMN ingest_phase VARCHAR(64) NULL,
    ADD COLUMN ingest_progress_current INT NOT NULL DEFAULT 0,
    ADD COLUMN ingest_progress_total INT NOT NULL DEFAULT 0,
    ADD COLUMN ingest_error_message VARCHAR(1000) NULL,
    ADD COLUMN update_time DATETIME NULL;
