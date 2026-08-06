# Benchmark 实验报告（2026-08-05）

本轮按路线实际执行了对话容量、模型故障/超时和工单并发三类实验。数字来自本地
`benchmark` profile 的 Locust CSV、服务端 ChatMetrics 日志、psutil 资源采样和
`/benchmark/resilience/models` 快照；报告中的“成功率”不把业务 `Result.code=0` 与
HTTP/网络失败混为一谈。

## 环境与边界

- 后端以 `benchmark` profile 运行在 `localhost:8081`；原有默认 profile 的 8080 实例未停止。
- MySQL 使用新建的 `ai_ticket_benchmark` 库，Redis 使用 DB 15；PgVector 只使用独立的
  `handbook_benchmark` 表；Elasticsearch 关闭。
- Chat 路由固定为 `NO_ANSWER`，模型为本地 Mock：首 token 基线延迟 80ms、token 间隔 20ms、
  32 tokens；服务端流空闲 timeout 为 500ms，客户端 read timeout 为 20s。
- 机器为 Windows/Java 21/Python 3.13，12 个逻辑 CPU；实验时工作树不是 clean commit，
  所以这些结果是可追溯的 smoke/baseline，不是生产 SLO 或最终简历数字。

## 对话容量

每档运行 12 秒，用户登录、创建独立 session，完整消费 SSE；TTFT 是收到首个非空传输分片，
stream-close 是流关闭时间。P95 单位 ms，RPS 是 Locust 的 `/chat TTFT` 请求速率。

| 并发 | 完整流数 | 客户端失败 | TTFT P95 | stream-close P95 | Chat RPS |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 5 | 32 | 0 | 98 | 1100 | 2.93 |
| 10 | 64 | 0 | 100 | 1100 | 5.85 |
| 20 | 128 | 0 | 110 | 1100 | 11.55 |
| 50 | 317 | 0 | 120 | 1100 | 28.68 |

资源采样峰值（50 并发档）为进程 CPU 166.3%（多核口径）、RSS 337.3 MiB、线程 118。
服务端 default 模型保持 CLOSED，timeoutEvents=0。

## 故障注入与模型超时

两个故障档均把 `fault-injection` Mock 模型切换到运行期策略，default 保持健康；客户端
看到的是自动降级后的完整流，因此“客户端 0 失败”与“主模型故障”可以同时成立。

| 场景 | fault 执行/失败 | Retry | timeout | fallback | 最终 breaker | 客户端流失败 | TTFT P95 / close P95 |
| --- | ---: | ---: | ---: | ---: | --- | ---: | --- |
| 首 token 前 FAILURE（10 用户，30s） | 174 / 174 | 20 | 0 | 174 | OPEN | 0 | 1900 / 2900 ms |
| HANG 空闲超时（5 用户，15s） | 38 / 38 | 10 | 15 | 38 | OPEN | 0 | 3100 / 4100 ms |

HANG 档明确产生 `timeoutEvents=15`，并验证首 token 前 timeout 会重试、熔断后降级；服务端
日志中的最终 ChatMetrics 多数为 SUCCESS（因为 default 成功），所以 timeout 数以 resilience
快照为准，不能只从最终 HTTP/业务成功率反推。

## 工单容量与热点并发

混合容量档为 20 用户、20 秒，共 672 个请求，87 个 `Result.code=0` 业务状态冲突；主要原因是
同一批用户在状态变化后继续回复/关闭/分派。登录、列表、详情和数据库请求均可达，业务冲突被
Locust 单独标记，未被当作网络故障。

热点档对同一 NEW 工单以 50 用户并发执行 assign：50 个操作中恰好 1 个 winner、49 个 conflict，
其中 7 个返回乐观锁“工单状态已变化”，其余为状态机拒绝。数据库核验结果为：

- 最终 `status=ASSIGNED`、`assignee_id=1`、`version=1`；
- `ticket_status_history` 只有 CREATE 1 条和 ASSIGN 1 条；
- `ticket_reply` 为 0 条。

这证明热点并发下状态机和乐观锁没有产生重复成功迁移。热点档资源峰值为进程 CPU 17.2%、
RSS 337.0 MiB、线程 112。

## 工件与复现

每一档的 `manifest.json`、Locust CSV/HTML、日志聚合 JSON、资源 CSV、resilience JSONL 和
Markdown 报告位于本地目录：

`benchmark/results/conversation-fault-ticket-20260805/`

场景参数和 runner 见 [benchmark/locustfiles/ENVIRONMENT.md](../benchmark/locustfiles/ENVIRONMENT.md)
与 [benchmark/run-locust-experiment.ps1](../benchmark/run-locust-experiment.ps1)。报告渲染器对缺失
输入显示 `N/A`，不会自动生成简历数字。

## 结论与限制

本轮已经证明三类实验可端到端执行、工件可聚合、模型 timeout/fallback 可观测、工单热点只有
一个状态迁移 winner。由于每档只有 12～30 秒、未做正式 warm-up/重复置信区间，且工作树包含
其他未提交变更，当前数字只作为第一轮 baseline；正式简历量化前应在 clean commit 上按同一
manifest 重复至少 3 轮，并补充稳定期 P95/P99、错误预算和长时间资源趋势。
