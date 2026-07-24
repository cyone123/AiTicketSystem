ALTER TABLE document_ingest_job
    ADD COLUMN lease_token VARCHAR(64) NULL AFTER lease_owner;
