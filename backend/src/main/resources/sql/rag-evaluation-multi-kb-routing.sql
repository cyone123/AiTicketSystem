-- Add explicit multi-knowledge-base routing ground truth and result fields
-- to an existing RAG evaluation installation.

ALTER TABLE rag_eval_case
    ADD COLUMN expected_knowledge_base_ids TEXT NULL
        COMMENT 'JSON array of expected knowledge base ids'
        AFTER expected_route;

ALTER TABLE rag_eval_case_result
    ADD COLUMN selected_knowledge_base_ids TEXT NULL
        COMMENT 'JSON array of routed knowledge base ids'
        AFTER route_decision;

ALTER TABLE rag_eval_run
    MODIFY COLUMN retrieval_config_snapshot MEDIUMTEXT NULL;
