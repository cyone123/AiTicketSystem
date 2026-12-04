-- AiTicketSystem MySQL 8.0 schema. Select an empty database before importing.
SET NAMES utf8mb4;

-- Users, conversations and model administration
CREATE TABLE `user` (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(255) NOT NULL,
    password VARCHAR(255) NOT NULL,
    role ENUM('admin', 'user') NOT NULL DEFAULT 'user',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE `session` (
    id VARCHAR(255) NOT NULL PRIMARY KEY,
    user_id BIGINT NULL,
    title VARCHAR(255) NULL,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    user_feedback VARCHAR(255) NULL,
    KEY idx_session_user_update_time (user_id, update_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE message_feedback (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id VARCHAR(255) NULL,
    user_id BIGINT NULL,
    message_index INT NULL,
    feedback ENUM('NONE', 'HELPFUL', 'NOT_HELPFUL') NOT NULL DEFAULT 'NONE',
    KEY idx_message_feedback_user_session_message (user_id, session_id, message_index)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE model_config (
    id INT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    type VARCHAR(255) NULL,
    model_id VARCHAR(255) NULL,
    base_url VARCHAR(255) NULL,
    api_key VARCHAR(255) NULL,
    model_name VARCHAR(255) NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    status INT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_model_config_model_id (model_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE system_prompt (
    id INT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(255) NULL,
    content TEXT NULL,
    status INT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE model_call_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NULL,
    session_id BIGINT NULL,
    total_token_usage BIGINT NULL,
    ttft_ms BIGINT NULL,
    total_duration_ms BIGINT NULL,
    last_conversation_time DATETIME NULL,
    KEY idx_model_call_log_conversation_time (last_conversation_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- Ticket workflow
CREATE TABLE ticket (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(255) NULL,
    content TEXT NULL,
    user_id BIGINT NULL,
    status INT NOT NULL DEFAULT 1 COMMENT '1=new, 2=assigned, 3=in progress, 4=closed, 5=cancelled',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    assignee_id BIGINT NULL,
    assigned_at DATETIME NULL,
    update_time DATETIME NULL,
    closed_at DATETIME NULL,
    cancelled_at DATETIME NULL,
    version INT NOT NULL DEFAULT 0,
    KEY idx_ticket_user_create_time (user_id, create_time),
    KEY idx_ticket_status_create_time (status, create_time),
    KEY idx_ticket_assignee_status (assignee_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE ticket_reply (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    ticket_id BIGINT NOT NULL,
    user_id BIGINT NULL,
    reply_content TEXT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_ticket_reply_ticket_time (ticket_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE ticket_status_history (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    ticket_id BIGINT NOT NULL,
    from_status INT NULL,
    to_status INT NOT NULL,
    action VARCHAR(32) NOT NULL,
    operator_id BIGINT NOT NULL,
    operator_role VARCHAR(32) NULL,
    assignee_id BIGINT NULL,
    reason VARCHAR(500) NULL,
    create_time DATETIME NOT NULL,
    KEY idx_ticket_status_history_ticket_id (ticket_id),
    KEY idx_ticket_status_history_create_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- Knowledge bases, source files and durable ingestion jobs
CREATE TABLE knowledge_base (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(500) NOT NULL,
    status TINYINT NOT NULL DEFAULT 1,
    create_time DATETIME NOT NULL,
    update_time DATETIME NOT NULL,
    UNIQUE KEY uk_knowledge_base_name (name),
    KEY idx_knowledge_base_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE source_document (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(255) NULL,
    storage_name VARCHAR(255) NOT NULL COMMENT 'Local filename or minio://bucket/object',
    knowledge_base_id BIGINT NOT NULL,
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    status INT NOT NULL DEFAULT 0,
    current_ingest_job_id BIGINT NULL,
    ready_ingest_version VARCHAR(64) NULL,
    ingest_phase VARCHAR(64) NULL,
    ingest_progress_current INT NOT NULL DEFAULT 0,
    ingest_progress_total INT NOT NULL DEFAULT 0,
    ingest_error_message VARCHAR(1000) NULL,
    update_time DATETIME NULL,
    KEY idx_source_document_knowledge_base (knowledge_base_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

CREATE TABLE document_ingest_job (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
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
    parse_fingerprint VARCHAR(64) NULL,
    parse_task_id VARCHAR(255) NULL,
    parse_file_id VARCHAR(255) NULL,
    parse_started_at DATETIME NULL,
    parse_artifact_path VARCHAR(1024) NULL,
    parse_upload_url TEXT NULL,
    parse_upload_completed TINYINT(1) NULL,
    error_message VARCHAR(1000) NULL,
    active_flag TINYINT NULL DEFAULT 1 COMMENT 'Terminal jobs store NULL',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at DATETIME NULL,
    finished_at DATETIME NULL,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_document_ingest_active (document_id, active_flag),
    KEY idx_document_ingest_claim (active_flag, status, lease_until, create_time),
    KEY idx_document_ingest_document (document_id),
    KEY idx_document_ingest_version (ingest_version),
    KEY idx_ingest_parse_reuse (document_id, parse_fingerprint)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

-- RAG evaluation and online tracing
CREATE TABLE rag_eval_dataset (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(128) NOT NULL,
    description VARCHAR(1000) NULL,
    version INT NOT NULL DEFAULT 1,
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    owner_id BIGINT NULL,
    create_time DATETIME NOT NULL,
    update_time DATETIME NOT NULL,
    UNIQUE KEY uk_rag_eval_dataset_name_version (name, version),
    INDEX idx_rag_eval_dataset_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT 'RAG评估数据集';

CREATE TABLE rag_eval_case (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    dataset_id BIGINT NOT NULL,
    question TEXT NOT NULL,
    expected_answer TEXT NULL,
    expected_route VARCHAR(32) NOT NULL DEFAULT 'LOCAL_KB',
    expected_knowledge_base_ids TEXT NULL COMMENT 'JSON array of expected knowledge base ids',
    expected_source_doc_ids TEXT NULL COMMENT 'JSON array of source document ids',
    expected_chunk_ids TEXT NULL COMMENT 'JSON array of source_doc_id:chunk_index identifiers',
    category VARCHAR(64) NULL,
    difficulty VARCHAR(32) NULL,
    tags VARCHAR(500) NULL,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    review_status VARCHAR(32) NOT NULL DEFAULT 'READY',
    create_time DATETIME NOT NULL,
    update_time DATETIME NOT NULL,
    INDEX idx_rag_eval_case_dataset (dataset_id),
    INDEX idx_rag_eval_case_route (expected_route),
    INDEX idx_rag_eval_case_enabled (enabled),
    INDEX idx_rag_eval_case_review (review_status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT 'RAG评估样例';

CREATE TABLE rag_eval_run (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    dataset_id BIGINT NOT NULL,
    dataset_version INT NOT NULL,
    name VARCHAR(128) NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    model_id VARCHAR(128) NOT NULL,
    prompt_snapshot TEXT NULL,
    retrieval_config_snapshot MEDIUMTEXT NULL,
    evaluator_config_snapshot TEXT NULL,
    worker_id VARCHAR(128) NULL,
    worker_version VARCHAR(64) NULL,
    baseline_run_id BIGINT NULL,
    aggregate_metrics TEXT NULL COMMENT 'JSON object',
    threshold_result TEXT NULL COMMENT 'JSON object',
    error_message VARCHAR(1000) NULL,
    started_at DATETIME NULL,
    finished_at DATETIME NULL,
    create_time DATETIME NOT NULL,
    update_time DATETIME NOT NULL,
    INDEX idx_rag_eval_run_dataset (dataset_id),
    INDEX idx_rag_eval_run_status (status),
    INDEX idx_rag_eval_run_baseline (baseline_run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT 'RAG评估运行';

CREATE TABLE rag_eval_case_result (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    run_id BIGINT NOT NULL,
    case_id BIGINT NOT NULL,
    trace_id BIGINT NULL,
    answer MEDIUMTEXT NULL,
    metrics TEXT NULL COMMENT 'JSON object',
    pass_flag TINYINT(1) NULL,
    latency_ms BIGINT NULL,
    token_usage BIGINT NULL,
    route_decision VARCHAR(32) NULL,
    selected_knowledge_base_ids TEXT NULL COMMENT 'JSON array of routed knowledge base ids',
    retrieved_chunk_ids TEXT NULL COMMENT 'JSON array',
    final_chunk_ids TEXT NULL COMMENT 'JSON array',
    error_message VARCHAR(1000) NULL,
    review_status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    create_time DATETIME NOT NULL,
    update_time DATETIME NOT NULL,
    UNIQUE KEY uk_rag_eval_case_result_run_case (run_id, case_id),
    INDEX idx_rag_eval_case_result_run (run_id),
    INDEX idx_rag_eval_case_result_case (case_id),
    INDEX idx_rag_eval_case_result_trace (trace_id),
    INDEX idx_rag_eval_case_result_pass (pass_flag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT 'RAG评估单样例结果';

CREATE TABLE rag_trace (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    request_id VARCHAR(64) NOT NULL,
    trace_type VARCHAR(32) NOT NULL DEFAULT 'ONLINE',
    user_id BIGINT NULL,
    session_id VARCHAR(128) NULL,
    message_index INT NULL,
    question TEXT NULL,
    answer_preview VARCHAR(1000) NULL,
    route_decision VARCHAR(32) NULL,
    selected_knowledge_base_ids TEXT NULL COMMENT 'JSON array of routed knowledge base ids',
    transformed_query VARCHAR(1000) NULL,
    vector_hits TEXT NULL COMMENT 'JSON array',
    bm25_hits TEXT NULL COMMENT 'JSON array',
    fused_hits TEXT NULL COMMENT 'JSON array',
    final_chunk_ids TEXT NULL COMMENT 'JSON array',
    rerank_scores TEXT NULL COMMENT 'JSON object',
    model_id VARCHAR(128) NULL,
    fallback_model_id VARCHAR(128) NULL,
    latency_ms BIGINT NULL,
    token_usage BIGINT NULL,
    feedback VARCHAR(32) NULL,
    error_message VARCHAR(1000) NULL,
    sampled TINYINT(1) NOT NULL DEFAULT 1,
    evaluation_linked TINYINT(1) NOT NULL DEFAULT 0,
    create_time DATETIME NOT NULL,
    UNIQUE KEY uk_rag_trace_request_id (request_id),
    INDEX idx_rag_trace_user_session (user_id, session_id),
    INDEX idx_rag_trace_type_time (trace_type, create_time),
    INDEX idx_rag_trace_feedback (feedback),
    INDEX idx_rag_trace_eval_linked (evaluation_linked)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT 'RAG链路追踪';

-- The chat endpoints need an enabled system prompt.
INSERT INTO system_prompt (title, content, status)
VALUES ('默认客服助手',
        '你是企业服务台助手。请根据提供的知识库或检索资料回答问题，并清楚说明依据。资料不足时请如实说明，并在需要人工处理时引导用户提交工单。',
        1);
