-- Multi knowledge-base migration.
-- This migration intentionally does not backfill legacy documents or chunks.
-- Before applying it, remove existing source_document/document_ingest_job rows,
-- clear the configured PgVector table, and recreate the Elasticsearch chunk index.

CREATE TABLE IF NOT EXISTS knowledge_base (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(500) NOT NULL,
    status TINYINT NOT NULL DEFAULT 1,
    create_time DATETIME NOT NULL,
    update_time DATETIME NOT NULL,
    UNIQUE KEY uk_knowledge_base_name (name),
    KEY idx_knowledge_base_status (status)
) COMMENT '知识库目录';

ALTER TABLE source_document
    ADD COLUMN knowledge_base_id BIGINT NOT NULL,
    ADD KEY idx_source_document_knowledge_base (knowledge_base_id);
