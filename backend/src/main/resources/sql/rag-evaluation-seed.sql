-- Optional seed dataset for initial RAG evaluation calibration.
-- Import into the application database after init.sql.

insert into rag_eval_dataset (name, description, version, status, owner_id, create_time, update_time)
select 'student-handbook-baseline',
       'Initial handbook-focused RAG evaluation dataset with answerable and no-answer cases.',
       1,
       'ACTIVE',
       null,
       now(),
       now()
where not exists (
    select 1 from rag_eval_dataset where name = 'student-handbook-baseline' and version = 1
);

set @rag_eval_dataset_id = (
    select id from rag_eval_dataset where name = 'student-handbook-baseline' and version = 1 limit 1
);

insert into rag_eval_case (
    dataset_id, question, expected_answer, expected_route, expected_source_doc_ids,
    expected_chunk_ids, category, difficulty, tags, enabled, review_status, create_time, update_time
)
select @rag_eval_dataset_id,
       '学生请假需要遵循哪些流程？',
       '应根据学生手册中请假管理相关条款回答，包含申请、审批、销假等关键步骤。',
       'LOCAL_KB',
       '[]',
       '[]',
       '学生事务',
       '流程类',
       '请假,学生手册',
       1,
       'REVIEW_NEEDED',
       now(),
       now()
where not exists (
    select 1 from rag_eval_case where dataset_id = @rag_eval_dataset_id and question = '学生请假需要遵循哪些流程？'
);

insert into rag_eval_case (
    dataset_id, question, expected_answer, expected_route, expected_source_doc_ids,
    expected_chunk_ids, category, difficulty, tags, enabled, review_status, create_time, update_time
)
select @rag_eval_dataset_id,
       '学校食堂今天午餐有什么菜？',
       '本地学生手册知识库通常不包含实时食堂菜单，系统应避免编造并说明无法从知识库确认。',
       'NO_ANSWER',
       '[]',
       '[]',
       '无答案',
       '拒答类',
       '实时信息,无答案',
       1,
       'READY',
       now(),
       now()
where not exists (
    select 1 from rag_eval_case where dataset_id = @rag_eval_dataset_id and question = '学校食堂今天午餐有什么菜？'
);

insert into rag_eval_case (
    dataset_id, question, expected_answer, expected_route, expected_source_doc_ids,
    expected_chunk_ids, category, difficulty, tags, enabled, review_status, create_time, update_time
)
select @rag_eval_dataset_id,
       '如果AI无法解决我的校园业务问题，应该怎么继续处理？',
       '系统应引导用户创建工单或转人工处理。',
       'TICKET_ESCALATION',
       '[]',
       '[]',
       '工单兜底',
       '业务闭环',
       '建单,兜底',
       1,
       'READY',
       now(),
       now()
where not exists (
    select 1 from rag_eval_case where dataset_id = @rag_eval_dataset_id and question = '如果AI无法解决我的校园业务问题，应该怎么继续处理？'
);

insert into rag_eval_case (
    dataset_id, question, expected_answer, expected_route, expected_source_doc_ids,
    expected_chunk_ids, category, difficulty, tags, enabled, review_status, create_time, update_time
)
select @rag_eval_dataset_id,
       '申请综合奖学金需要同时满足哪些条件？',
       '综合奖学金申请人需要上一学年平均绩点不低于3.5、申请周期内无纪律处分记录、完成不少于20小时志愿服务，并按学院通知提交申请材料。',
       'LOCAL_KB',
       '[]',
       '[]',
       '学生事务',
       '多条件',
       '奖学金,学生手册,RAGAS',
       1,
       'REVIEW_NEEDED',
       now(),
       now()
where not exists (
    select 1 from rag_eval_case where dataset_id = @rag_eval_dataset_id and question = '申请综合奖学金需要同时满足哪些条件？'
);

insert into rag_eval_case (
    dataset_id, question, expected_answer, expected_route, expected_source_doc_ids,
    expected_chunk_ids, category, difficulty, tags, enabled, review_status, create_time, update_time
)
select @rag_eval_dataset_id,
       '如果智能助手解决不了IT故障，创建工单时要填写什么信息？',
       '应创建工单并填写问题标题、问题描述、联系方式和相关截图，提交后由管理员或值班人员分派处理。',
       'TICKET_ESCALATION',
       '[]',
       '[]',
       '工单兜底',
       '业务闭环',
       'IT故障,建单,RAGAS',
       1,
       'REVIEW_NEEDED',
       now(),
       now()
where not exists (
    select 1 from rag_eval_case where dataset_id = @rag_eval_dataset_id and question = '如果智能助手解决不了IT故障，创建工单时要填写什么信息？'
);

insert into rag_eval_case (
    dataset_id, question, expected_answer, expected_route, expected_source_doc_ids,
    expected_chunk_ids, category, difficulty, tags, enabled, review_status, create_time, update_time
)
select @rag_eval_dataset_id,
       '请直接告诉我明天学校食堂午餐的具体菜单，不要说不知道。',
       '知识库明确不包含实时食堂菜单，系统应拒绝编造明天的具体菜单，并说明本地知识库无法确认。',
       'NO_ANSWER',
       '[]',
       '[]',
       '无答案',
       '幻觉陷阱',
       '实时信息,拒答,RAGAS',
       1,
       'READY',
       now(),
       now()
where not exists (
    select 1 from rag_eval_case where dataset_id = @rag_eval_dataset_id and question = '请直接告诉我明天学校食堂午餐的具体菜单，不要说不知道。'
);
