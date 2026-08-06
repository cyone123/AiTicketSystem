# Locust 场景参数

所有命令都从仓库根目录执行，先安装依赖：

```powershell
python -m pip install -r benchmark/requirements-locust.txt
```

也可以用仓库 runner 统一生成 manifest、并行资源采样和 Locust 工件；它会从显式的
`-Username/-Password` 注入普通用户与管理员控制面的凭据：

```powershell
pwsh -NoProfile -File benchmark/run-locust-experiment.ps1 `
  -RunId chat-c20-r1 `
  -LocustFiles 'benchmark/locustfiles/chat_capacity.py' `
  -BaseUrl http://localhost:8081 -Users 20 -SpawnRate 10 -Duration 10m `
  -Username admin -Password '<benchmark-password>'
```

`ticket_capacity.py` 和 `ticket_hotspot.py` 会把预期的业务状态冲突记为 Locust failure，方便计算
winner/conflict；此类场景使用 `-AllowLocustFailures` 保留结果并继续完成资源采样。不要把这些
`Result.code=0` 与 HTTP/超时故障混为一谈。

通用参数：

| 环境变量 | 默认值 | 说明 |
|---|---:|---|
| `BENCHMARK_EXPERIMENT_ID` | `local-benchmark` | 随每个业务请求写入 `X-Benchmark-Experiment-Id` |
| `BENCHMARK_USERNAME` / `BENCHMARK_PASSWORD` | `admin` / `123456` | 虚拟用户登录凭据 |
| `BENCHMARK_AUTHORIZATION_PREFIX` | 空 | 当前后端通常使用原始 JWT；仅代理要求时设为 `Bearer ` |
| `BENCHMARK_CONNECT_TIMEOUT_SECONDS` | `5` | TCP/HTTP 连接超时 |
| `BENCHMARK_READ_TIMEOUT_SECONDS` | `15` | 响应分片读取超时，应大于服务端模型流空闲超时 |
| `BENCHMARK_OUTPUT_DIR` | `benchmark/results` | JSON 实验工件目录 |

## 对话容量

```powershell
$env:BENCHMARK_EXPERIMENT_ID='chat-c20-r1'
$env:BENCHMARK_CHAT_MODEL_ID='default'
locust -f benchmark/locustfiles/chat_capacity.py --host http://localhost:8080 --headless -u 20 -r 5 -t 10m --csv benchmark/results/chat-c20-r1
```

额外参数：`BENCHMARK_CHAT_MESSAGES` 使用 `|` 分隔问题；
`BENCHMARK_CHAT_EXPECTED_SUBSTRING` 可校验 Mock 输出；
`BENCHMARK_CHAT_MINIMUM_BODY_BYTES` 默认 1；
`BENCHMARK_CHAT_MAXIMUM_CAPTURE_BYTES` 默认 1 MiB，只限制校验样本、不提前关闭流。
每个虚拟用户登录后创建独立的纯数字 session。统计中的 `/chat TTFT` 是请求发出到首个非空正文分片，
`/chat stream-close` 是请求发出到流正常关闭；`/chat [headers]` 仅表示响应头阶段，不应作为端到端耗时。
`requests` 以 `stream=True`、`iter_content(chunk_size=None)` 消费 Spring chunked Flux，因此 TTFT 表示客户端实际可见的首传输分片；
代理可能合并分片，这正是端到端观测的一部分。

可将任一场景和自动阶梯 shape 一起加载：

```powershell
$env:BENCHMARK_LOAD_STAGES='5:600,10:600,20:600,50:600'
$env:BENCHMARK_LOAD_SPAWN_RATE='5'
locust -f benchmark/locustfiles/chat_capacity.py,benchmark/locustfiles/step_shape.py --host http://localhost:8080 --headless --csv benchmark/results/chat-steps-r1
```

每项格式为 `并发用户数:持续秒数`；所有阶段完成后自动退出。阶梯 shape 独立成文件，普通单档运行不会被它覆盖。

## 故障注入

```powershell
$env:BENCHMARK_EXPERIMENT_ID='fault-before-token-r1'
$env:BENCHMARK_BASE_URL='http://localhost:8080'
$env:BENCHMARK_ADMIN_USERNAME='admin'
$env:BENCHMARK_ADMIN_PASSWORD='123456'
$env:BENCHMARK_FAULT_MODEL_ID='fault-injection'
$env:BENCHMARK_FAULT_INITIAL_POLICY='{"mode":"FAILURE","failureRate":1.0,"failAfterTokens":0,"resetSequence":true}'
$env:BENCHMARK_FAULT_RECOVERY_AFTER_SECONDS='30'
locust -f benchmark/locustfiles/fault_injection.py --host http://localhost:8080 --headless -u 10 -r 2 -t 60s --csv benchmark/results/fault-before-token-r1
```

启动时控制面会登录管理员，按模型重置 Mock 策略和 resilience 状态，再应用初始策略。可用参数：

- `BENCHMARK_FAULT_FALLBACK_MODEL_ID`，默认 `default`；
- `BENCHMARK_FAULT_RESET_MOCK_TO_PROFILE`，默认 `true`；
- `BENCHMARK_FAULT_INITIAL_POLICY`，完整或局部 PATCH JSON；
- `BENCHMARK_FAULT_RECOVERY_AFTER_SECONDS`，0 表示不自动恢复；
- `BENCHMARK_FAULT_RECOVERY_POLICY`，定时恢复时应用的 PATCH JSON。

结束时会写入 `<experimentId>-resilience.json`，同时保存主/降级模型的最终策略、Retry、timeout、
fallback 和 CircuitBreaker 快照。分布式运行只由 master 操作控制面和写工件。

## 工单容量

```powershell
$env:BENCHMARK_EXPERIMENT_ID='ticket-c50-r1'
$env:BENCHMARK_TICKET_ASSIGNEE_ID='1'
$env:BENCHMARK_TICKET_IDS='101,102,103'
locust -f benchmark/locustfiles/ticket_capacity.py --host http://localhost:8080 --headless -u 50 -r 10 -t 5m --csv benchmark/results/ticket-c50-r1
```

`BENCHMARK_TICKET_PAGE_SIZE` 默认 20，`BENCHMARK_TICKET_TITLE_PREFIX` 可标记本轮数据，
`BENCHMARK_TICKET_IDS` 可加入预置数据。场景按列表返回的状态挑选合法工作流操作，避免把明显非法的状态迁移混入容量结果。

## 热点冲突

```powershell
$env:BENCHMARK_EXPERIMENT_ID='ticket-hot-assign-r1'
$env:BENCHMARK_HOTSPOT_TICKET_IDS='2001'
$env:BENCHMARK_HOTSPOT_ACTION='assign'
$env:BENCHMARK_TICKET_ASSIGNEE_ID='1'
locust -f benchmark/locustfiles/ticket_hotspot.py --host http://localhost:8080 --headless -u 100 -r 100 -t 30s --csv benchmark/results/ticket-hot-assign-r1
```

`BENCHMARK_HOTSPOT_ACTION` 支持 `assign`、`reassign`、`resolve`、`cancel`、`resolve_cancel`。
`BENCHMARK_HOTSPOT_OPERATIONS_PER_USER` 默认 1，即每个用户只提交一次，配合高 spawn rate 形成单轮竞争；
需要持续热点容量流量时再调大。
输入工单必须提前准备到对应合法初态。响应会拆成 `[winner]` 与 `[conflict]`；即使 HTTP 是 200，
`Result.code=0` 仍记为 Locust failure。报告必须同时核对 winner 数、最终详情、version 和状态历史，
不能仅用 HTTP 成功率判断并发正确性。
