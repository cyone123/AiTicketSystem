-- Optional companion migration for installations that already enabled rag_trace.
ALTER TABLE rag_trace
    ADD COLUMN selected_knowledge_base_ids TEXT NULL
        COMMENT 'JSON array of routed knowledge base ids'
        AFTER route_decision;
