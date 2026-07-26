-- 主对话响应指标落库：首 token 延迟 + 本轮对话总耗时
-- 存量数据这两列为 NULL（历史对话无法回填），统计时需过滤 NULL。

ALTER TABLE model_call_log
    ADD COLUMN ttft_ms BIGINT NULL COMMENT '首token延迟(ms)：请求进入本轮对话->首个token产出，含上下文加载/RAG检索/重试' AFTER total_token_usage,
    ADD COLUMN total_duration_ms BIGINT NULL COMMENT '本轮对话总耗时(ms)：请求进入本轮对话->流式输出结束' AFTER ttft_ms;
