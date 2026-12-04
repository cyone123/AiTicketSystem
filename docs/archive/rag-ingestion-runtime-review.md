# RAG 文档索引运行时 - 架构审查报告

审查日期：2026-07-26
审查范围：`backend/.../ai/preprocessor/`、`backend/.../service/DocumentIngestJobService.java`、`ai/config/RagConfiguration.java`(PgVector 池)、`config/AsyncConfig.java`(三线程池)、`ai/utils/EmbeddingStoreIngestorUtils.java`、`mapper/DocumentIngestJobMapper.java`
对应提交：`794608d`(指标日志) / `34648a8`(租约 fencing + PgVector 独立池 + 进度节流) / `ddba9d8`(有界并发 embedding 流水线)

## 0. 设计目标与整体判断

本套系统的四个设计目标（第 4 个为隐性的、由实现细节承担）：

1. **请求与索引解耦**：上传/提交请求瞬间返回 durable job，前端轮询；HTTP 连接不持长任务。
2. **并发批量 embedding**：多 worker 抢任务 + 单文档内有界并发投批 + 向量批合并写库。
3. **降低 DB 压力**：进度节流、PgVector 独立连接池、批插 `reWriteBatchedInserts`。
4. **半成品永不外露**（隐性目标）：`ingest_version` 版本隔离 + `ReadyDocumentContentRetriever` 仅服务 `ready_ingest_version` + 租约 fencing token 防崩溃恢复误写。

**整体结论**：架构是扎实的，没有致命缺陷。租约 fencing、有界并发、版本隔离、进度节流这几块设计到位。但有几个正确性边界与若干有意义的提升点。下文按"严重度 → 类型"组织，共 16 项，其中：

- 正确性问题 4 项（建议修，1 项审查后撤回）
- 健壮性 / 容错 4 项
- 可观测性 / 运维 3 项
- 代码 / 局部细节 5 项

## 1. 优先级总览

| # | 标题 | 类型 | 改动量 | 价值 |
| --- | --- | --- | --- | --- |
| 6 | embedding 限流未做局部重试/退避，整文档白跑 | 容错 | 中 | **高** |
| 8 | 多 worker 惊群，缺 `FOR UPDATE SKIP LOCKED` | 并发正确性/性能 | 小(SQL 一行) | 高 |
| 7 | 不可重试错误仍走 `RETRY_WAITING` 耗尽重试 | 容错逻辑 | 小 | 中高 |
| 9 | 指标只落日志，未接 Micrometer | 可观测 | 小 | 中高 |
| 2 | ES 镜像"整批灌"，非流水线，大文档内存尖刺 | 性能/内存 | 中 | 中 |
| 1 | `maxInFlight` 取 `min` 语义，单文档吞吐被压低 | 吞吐 | 小 | 中 |
| 10 | 进度卡住不可见，缺 `last_progress_at` | 可观测 | 小 | 中 |
| 3' | 旧版向量孤儿无 GC | 资源 | 中 | 中 |
| 11 | `workerId` 塞进 `lease_owner`，运维不便 | 运维 | 小 | 低中 |
| 14 | `embedding-batch-size` 误填 0 静默退化到 1 | 防御 | 极小 | 低中 |
| 12 | `Error` 直接抛出绕开 `failJob`(故意，需注释) | 可读性 | 极小 | 低 |
| 13 | `fencedUpdate` 命名掩盖了 4 重谓词 | 可读性 | 极小 | 低 |
| 15 | `IngestionMetrics` `synchronized` 轻微争用 | 性能 | 极小 | 低 |
| 16 | `submit` 里 afterCommit 的 fallback 分支是死代码 | 可读性 | 极小 | 低 |
| 3 | 旧版双删一致性(已确认 PgVector+ES 双删) | — | — | 撤回 |
| 4 | `selectActiveByDocumentId` 不带 `lease_until` | 展示层 | 极小 | 低 |


---

## 2. 一图串联（调用链全景）

```
前端点索引(/document/ingest) → 瞬间返回 jobId
  → submit: 校验可索引状态 → 查/建 durable job(PENDING/SUBMITTED, ingest_version=UUID)
            → 刷新 source_document 快照(current_ingest_job_id/phase/progress)
            → afterCommit 唤醒(triggerAfterCommit)
  → workerLoop(documentIngestExecutor, 长驻 workerCount 个)
      → selectClaimableJobs: PENDING / 到期 RETRY_WAITING / 到期 RUNNING(崩溃残留)
      → claimJob(CAS 抢租约: lease_owner+lease_token+lease_until, fencing)
      → startHeartbeat(documentIngestHeartbeatExecutor, interval ≤ leaseTimeout/3)
      → ingestorUtils.ingest(document, job, ThrottledProgressReporter)
          → IngestionRunContext.from(jobId, ingestVersion, props, reporter, metrics)
          → 主线程: 选解析器(PDFBox/Tika) + loadDocument [phase=PARSING, metrics.parsing]
          → preprocess: clean → 选切片策略 → PrioritySeparatorDocumentSplitter
                        → addMetadata(source_doc_id/ingest_version/...) → 去重 → 质检 → maxChunkCount 限流
          → runEmbeddingPipeline(documentEmbeddingExecutor):
                ExecutorCompletionService + 滑动窗口(maxInFlight)
                → embedAll 一批 → VectorBatchAccumulator 合并到 vectorWriteBatchSize
                                  → embeddingStore.addAll(PgVector 独立池, reWriteBatchedInserts)
                → 池满则 BlockingRejectedExecutionHandler 可中断阻塞反压
          → accumulator.flush()
          → elasticsearchChunkIndexService.indexSegments(全量, bulk) [phase=BM25_INDEXING]
      → leaseGuard.assertOwned()
      → completeJob(fenced 双表):
            job: status=SUCCEEDED, 清租约, active_flag=null, finished_at
            doc: WhereClause current_ingest_job_id, ready_ingest_version=新, status=READY
          → cleanupPreviousVersion: 删旧 ready_ingest_version(PgVector + ES 双删)
          → markEvaluationCasesReviewNeeded
      或异常 → failJob:
            renewLease 自检还持租约(0 行则 return 不动状态)
            → deleteEmbeddingsByVersion(本次 ingestVersion) 按版本回滚半成品
            → attemptCount<retryLimit ? RETRY_WAITING(lease_until=+5s) : 终态 FAILED
            → 文档保持 READY(若有历史成功版) 否则 FAILED
  崩溃/租约丢失: lease_token fencing → 旧 worker 写 0 行 → LostLeaseException → clean abandon(不 failJob)
```

关键约束：`ReadyDocumentContentRetriever` 只服务 `chunk.ingest_version == document.ready_ingest_version`，于是索引到一半的文档对外不可见——这是第 4 个隐性目标的实现基础。


---

## 3. 正确性问题（建议修）

### F-1 ⚙【吞吐】`maxInFlight = min(perDoc, globalConcurrency)` 语义错配，单文档吞吐被压低

- **定位**：`DocumentPreprocessingService.effectiveMaxInFlight(IngestionRunContext)`
  ```java
  return Math.min(context.getEmbeddingMaxInFlightPerDocument(), globalConcurrency);
  ```
- **现象**：`embeddingMaxInFlightPerDocument`(默认 2) 与 `embeddingConcurrency`(默认 4, **池总大小**) 取 min = 2。
  - 反向受害：当仅 1 个文档在跑时，它最多只用 2 路并发 embed，剩下 2 个池线程永远空闲 → 单文档吞吐被人为压到全局上限的一半。
  - 这把"per-doc 上限"（对共享池容量的软分片）和"全局并发常量"两件本该独立的事混在一处。
- **修法**：per-doc 上限语义应是"对池容量的预订/分片"，而非和全局取 min。在已知活跃文档数（即 worker 在流水中跑 ingest 的并发度，可由 `documentIngestExecutor` 活跃任务数估计）时按比例分：
  ```java
  // perDoc 是对池容量 embeddingConcurrency 的软分片
  int share = Math.max(1, poolSize / activeDocCount);
  return Math.max(1, Math.min(perDoc, share));
  ```
  最简兜底：保持 `workerCount == embeddingConcurrency` 的约束时，per-doc 上限直接 = `embeddingConcurrency / workderCount`（=1，但这等于退化到只让单 worker 串行用池——要重新设计并发模型）。建议给 `effectiveMaxInFlight` 加注释明确"perDoc 为预留席位,非上限取小",防止后人误读。

### F-2 ⚙【性能/内存】ES 镜像是"整批灌"而非流水线，大文档内存/时长尖刺

- **定位**：`DocumentPreprocessingService.embedAndPersistBatches` 尾部
  ```java
  elasticsearchChunkIndexService.indexSegments(sourceDocument, qualitySegments, elasticsearchBatchSize);
  ```
  在 `accumulator.flush()` 之后、向量全写完之后才一并喂全量 segments 给 ES。
- **现象**：
  - 向量侧峰值内存 = 一批 embedding 大小；**ES 侧峰值 = 全量 segment 对象驻留 + bulk 请求预构造**，大文档(几千段)明显；
  - ES 写在向量之后串到尾部，**不与向量写交叠**，总时长被拉长（流水线尾部加了一段串行 ES 时间）。
- **修法**：让 ES 复用 `VectorBatchAccumulator` 的回调节奏——在每个 `writeVectorBatch` 成功后**顺手**把同一批 segments 投 ES bulk（内部累积到 `elasticsearchBulkBatchSize` 再 flush）。这样：
  - ES 与 PgVector 同节奏流式落库，总时长回到 wall-clock = 慢者；
  - 复用已构造的 segment 对象，峰值内存回到批大小级。
  - 代价：ES 与 PgVector 不再解耦，一侧失败拖累另一侧。但语义上两者本就在同一 `ingest_version` 下"全成功/全回滚"，耦合是合理的，可接受。

### F-3 ✅【撤回】旧版向量删除一致性

- 初读 CLAUDE.md 时误以为 `cleanupPreviousVersion` 只删了 PgVector。
- 实际 `EmbeddingStoreIngestorUtils.deleteEmbeddingsByVersion(version)` 里**同时删了 PgVector 和 ES**:
  ```java
  embeddingStore.removeAll(... "ingest_version" = version);
  elasticsearchChunkIndexService.deleteByIngestVersion(version);
  ```
- **结论**：双删一致，本条撤回。真正的相关小坑见 F-3'（孤儿窗口）。

### F-3' ⚠【资源】删旧版窗口若崩溃 → 旧版向量成孤儿（查询不可见但占空间）

- **定位**：`completeJob`（fenced 写 DB `ready_ingest_version=新`）→ 之后才 `cleanupPreviousVersion`（删旧版向量）。
- **现象**：两步之间进程崩了 → DB 已指向新版，旧版向量仍在 PgVector/ES。
  - **不破坏一致性**：`ReadyDocumentContentRetriever` 只按 `ready_ingest_version` 检索，旧版残留在查询侧不可见。
  - **只是占空间**：反复重灌同一文档会越攒越多孤儿向量。代码里已有注释 `"remains hidden by ready-version filtering"`，说明团队知道，差一个兜底清理。
- **修法（低优先）**：加一个定期 GC job 扫"`source_document.ready_ingest_version` 之外的 `ingest_version` 段"批量删除；或将 `cleanupPreviousVersion` 失败行入重试队列。

### F-4 ⚠【展示层】`selectActiveByDocumentId` 包含 RUNNING 但不看 `lease_until`

- **定位**：`DocumentIngestJobMapper.selectActiveByDocumentId` 的 SQL 包 `status IN (PENDING, RUNNING, RETRY_WAITING)` 但**不带 `lease_until` 判断**，而 `selectClaimableJobs`(claim 用)是带的。
- **现象**：一个 RUNNNING job 的租约早已过期(worker 崩了)，`submit` 仍会把它当作"活跃 job"直接返回给前端；
  - 唤醒后 claim 会重新过租约 CAS,功能上**不会**误判,只是两次查询语义不一致；
  - 体验上"显示索引中但其实已卡住/正被重跑",前端无法提示"已卡住 N 分钟"。
- **修法（纯展示）**：`selectActiveByDocumentId` 顺带返回 `lease_until`/`attempt_count`/`update_time`,前端列加"距上次活动 X 分钟"提示。

---

## 4. 健壮性 / 容错提升

### F-5 ℹ【细节】`LeaseGuard.close()` 用 `cancel(false)`，不打断正在执行的 renewal

- **定位**：`DocumentIngestJobService.LeaseGuard.close()`
  ```java
  ScheduledFuture<?> current = future;
  if (current != null) { current.cancel(false); }
  ```
- **现象**：renewal 恰好在跑 `renewLease` SQL 时，本次执行不会被中断（`mayInterruptIfRunning=false`），会跑完一个已无意义的 UPDATE（0 行）。配合 `documentIngestExecutor` 的 `AbortPolicy`，优雅停机窗口内可能有少量空 renewal。
- **影响**：无害（一次空 DB 调用），**可忽略**。

### F-6 🔴【容错·高价值】embedding 限流未做局部重试/退避，整文档白跑

- **定位**：`DocumentPreprocessingService.embedBatch` 抛异常 → `propagateEmbeddingFailure` → `runEmbeddingPipeline` 抛出 → `processCandidate` catch → `failJob` → `RETRY_WAITING`(`lease_until=now+5s`)。
- **现象**：对一个 5000 段文档，跑到一半时 embedding 服务 429/超时，**整文档**进入重试：从头解析、重新切、重新 embed 已完成的 2000 段——纯浪费。`RETRY_WAITING` 5 秒后就重试,3 次都撞限流即永久 FAILED。
- **关键不对称**：系统对 chat 调用(`StreamingChatModel`)用了 Resilience4j 的 breaker+retry,但**对 `embeddingModel.embedAll` 这个同性质的外部不稳定依赖没用任何重试**。这是与已有基础设施的疏漏。
- **修法（按成本递增）**：
  - **(a) 短期最简**：`failJob` 的 `RETRY_WAITING` 用指数退避，`lease_until = now + backoff(attempt)`，5s → 30s → 120s,让限流窗口过去。
  - **(b) 中期**：在 `embedBatch` 层加 Resilience4j retry(复用现有 `ResilienceConfiguration` 思路,或为 embedding 注册一份独立 registry),只在该批耗尽重试后才让整文档失败——把"瞬时错误"挡在批次级,不让其升级为"文档级失败"。
  - **(c) 进阶**：把已成功落的 vectorBatch 作为 checkpoint(可复用 `progress_current`),重试时跳过已嵌入段——改动大，可后置。

### F-7 🟡【容错逻辑】不可重试错误也走 `RETRY_WAITING`，耗尽后才 FAILED

- **定位**：`enforceMaxChunkCount` 抛 `IllegalStateException("文档切片数量超过限制")` → 被 `processCandidate` 的 `catch (Exception e)` 统一吃成 `failJob` → `RETRY_WAITING`(`lease_until=+5s`)。
- **现象**：一个 50000 段注定超限的文档,5 秒后重试同样一份,白白耗掉 `attempt_count` 直到 FAILED。
- **同源**：解析格式错、文件损坏等"输入校验类不可重试错误"也走同样路径。
- **修法**：在 `failJob` 里区分"瞬时错误"与"不可重试错误"。给 `failJob` 加 `terminal` 参数,或引入特化异常 `NonRetryableIngestException`,`processCandidate` 捕到它直接走终态 FAILED,不进 `RETRY_WAITING`。

### F-8 🟡【并发正确性/性能·高价值】多 worker 各自 `SELECT ... LIMIT 1` → 惊群 + 重复 claim

- **定位**：`DocumentIngestJobService.processNextClaimableJob` → `selectClaimableJobs(now, retryLimit, 1)`,SQL 是 `SELECT ... ORDER BY create_time ASC LIMIT 1`,**没有 `FOR UPDATE SKIP LOCKED`**,且 `processCandidate` 不在事务里(`claimJob` 是裸 UPDATE 自恰)。
- **现象**：worker A 和 worker B 同时 LIMIT 1 都拿到同一条 PENDING,都去 `claimJob`,一个成功一个拿 0 行。`documentIngestExecutor` 是 `AbortPolicy` 长驻 `workerCount`(默认 4)个 worker,惊群不严重,但 `workerCount` 调大就明显放大无效 claim。
- **修法**：
  - **首选**：`SELECT` 加 `FOR UPDATE SKIP LOCKED` 并放进独立短事务包住 select+update,claim 完提交,后续处理不再持有行锁。
  - **更进一步**：若 `document_ingest_job` 在 PostgreSQL 上,可合并为单条 `UPDATE ... WHERE ... RETURNING *`(原子 claim + 取数据)。注意确认 `document_ingest_job` 是在 MySQL 还是 PgVector 库——MySQL 不原生支持 `RETURNING`,只有 Postgres 才有。
  - 退而求其次：即便不合并,只把 `SELECT ... FOR UPDATE SKIP LOCKED` 包进短事务,worker A 锁定那条时 worker B 直接跳过拿下一条,几乎零惊群。

---

## 5. 可观测性 / 运维提升

### F-9 🟡【可观测·中高价值】指标只落日志，未接 Micrometer

- **定位**：`EmbeddingStoreIngestorUtils.ingest` 的 `finally` 里 `log.info("文档入库指标: jobId=...")`。`IngestionMetrics` 累积的好东西(各阶段 ms、batchCount、chunkCount)最终只输出一行日志。
- **现象**：运维想看"入库 P99 时长 / 哪阶段最慢 / embedding 失败率",得 grep 日志正则抠数字,无法聚合统计。
- **修法（低成本高回报）**：把 `IngestionMetrics` 的值登记成 Micrometer `Timer`/`Counter`(Spring Boot Actuator 大概率已在依赖里),暴露 `/actuator/metrics`：
  - `rag.ingest.duration`(timer, tag: phase)
  - `rag.ingest.embedding.batch.count` / `rag.ingest.pgvector.write.batch.count`
  - `rag.ingest.job.result`(counter, tag: success/failed/retry)
  - 与现有 `WebSocketTask` 实时统计同源,复用前端面板即可。

### F-10 🟡【可观测】进度卡住不可见，缺"距上次进度"健康检查

- **定位**：`ThrottledProgressReporter` 的合流规则只看间隔/百分比,**没有"卡住"检测**。
- **现象**：一个文档 embedding 卡在 60% 二十分钟(外部 API hang),前端进度条不动,admin 也分不清"卡住"还是"真在跑慢"。
- **修法**：job 表加 `last_progress_at` 字段,`recordProgress` 更新它；前端列加"距上次进度 X 分钟",超阈值标红。配合租约超时(`lease_until`)就是天然的"健康检查",不用额外心跳。
- **与 F-4 联动**：`last_progress_at` 加上后,F-4 的"卡住提示"也自然有了数据源。

### F-11 ⚠【运维】`workerId` 塞进 `lease_owner`，多实例下运维不便

- **定位**：`DocumentIngestJobService.buildWorkerId()` 生成 `hostname-uuid`,`claimJob` 写进 `lease_owner`。租约是 worker 级别,多实例时哪个实例在跑哪个 job,得 `grep` `lease_owner` 拼接字符串拆解。
- **修法**：把 `workerId` 单独成列(不塞 `lease_owner`),便于"某实例假死 → 一条 SQL 找到它持有的所有 job 手动释放"的运维操作。`lease_owner` 可改为存 `hostname`,`lease_worker_token`/`lease_worker_id` 存 uuid——索引化后查询效率也好。

---

## 6. 代码 / 局部细节

### F-12 ℹ【可读性】`propagateEmbeddingFailure` 对 `Error` 直接 `throw`，绕开 `failJob`（故意，需注释）

- **定位**：`propagateEmbeddingFailure(Throwable cause)`
  ```java
  if (cause instanceof Error error) { throw error; }
  ```
- **现象**：`Error`(`OutOfMemoryError` 等)穿透 `runEmbeddingPipeline` 的 catch,而 `processCandidate` 的 `catch (Exception e)` **抓不住 Error**,于是 `failJob` 不执行,job 留在 RUNNING 直到租约过期才被别人捡。
- **判断**：OOM 场景这样其实是对的(别在 OOM 时还做 DB 操作),靠租约超时兜底。但行为不直观,**建议加注释明示**"Error 故意不走 failJob,靠租约超时兜底",别让后人误以为是漏写。

### F-13 ℹ【可读性】`fencedUpdate` 命名掩盖了"4 重谓词"

- **定位**：`fencedUpdate(job)`:
  ```java
  WHERE id=? AND status='RUNNING' AND lease_owner=? AND lease_token=?
  ```
- **现象**：名字"fenced"只暗示 fencing token,但谓词实际是**身份(worker) + 凭证(token) + 状态(RUNNING)**的复合,不只是一个 token。后人往里加字段时可能漏写谓词。
- **修法**：重命名 `leaseScopedUpdate`/`ownedRunningUpdate`,或在注释里写清"4 重谓词:身份+凭证+状态+主键"。

### F-14 ⚠【防御】`safeBatchSize` 误填 0 静默退化到 1

- **定位**：`DocumentPreprocessingService.safeBatchSize`
  ```java
  return batchSize == null || batchSize <= 0 ? 1 : batchSize;
  ```
- **现象**：yaml 误填 `embedding-batch-size: 0`(想表示"用默认"),实际变成"每批 1 段"——并发流水线退化成顺序且 SQL/HTTP 往返变 N 倍,且**静默退化**无告警。
- **修法**：启动时校验 `embeddingBatchSize >= 一个合理下限`(如 4),不合法直接 fail-fast,而不是退化到 1。`vectorWriteBatchSize`/`elasticsearchBulkBatchSize` 同理。

### F-15 ℹ【性能·极低优先】`IngestionMetrics` 用 `synchronized`

- **定位**：`IngestionMetrics` 每个 setter/getter 都 `synchronized`。embedding 4 路并发完成批次时 `recordEmbeddingBatch` 轻微争用。
- **现象**：量级很小(ms 级计时计批),无伤。
- **修法（可不动）**：若要更轻,用 `LongAdder` 计数 + `AtomicLong` 计时,或 `synchronized` 换 `StampedLock` 乐观读。极低优先。

### F-16 ℹ【可读性】`submit` 里 `triggerAfterCommit` 的 fallback 分支是死代码

- **定位**：`triggerAfterCommit`
  ```java
  if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      triggerAsync();
      return;
  }
  ```
- **现象**：`submit` 是 `@Transactional` 方法,进方法时同步管理几乎必然激活,此分支在正常调用路径上**永不命中**。
- **判断**：作为防御性 fallback 保留可接受(若未来有非事务调用方触发 commit 监听),无害。

### F-4 (此处补正文中未单列编号) ⚠ `selectActiveByDocumentId` 不带 `lease_until` 见 §3 F-4


---

## 7. 治理建议与实施顺序

按"投入产出比"建议的分阶段治理:

### 第一阶段（小改动、高回报，建议优先）
1. **F-8 惊群** — `SELECT` 加 `FOR UPDATE SKIP LOCKED` 包短事务,几乎零成本消除无效 claim,worker 数调大时收益放大。
2. **F-6 (a) embedding 限流指数退避** — 给 `RETRY_WAITING` 的 `lease_until` 用 `backoff(attempt)`,5s→30s→120s,让限流窗口过去。
3. **F-7 不可重 trot 错误直接终态 FAILED** — `NonRetryableIngestException` 分流,避免注定失败的文档白白耗重试次数。
4. **F-14 启动期 batch size fail-fast** — 一行校验,杜绝静默退化。

### 第二阶段（中等改动、中等回报）
5. **F-6 (b) embedding 批次级 Resilience4j 重试** — 把"瞬时错误"挡在批次级,不升级为"文档级失败",与 chat 侧的容错基础设施对齐。
6. **F-9 指标接 Micrometer** — 把已有的 `IngestionMetrics` 数据接到 Actuator,复用前端面板,运维可见性跃升。
7. **F-10 + F-4 `last_progress_at` 卡住检测** — job 表加字段,前端列加"距上次进度 X 分钟",超阈值标红。
8. **F-1 `maxInFlight` 语义修正** — 明确 perDoc 为池容量预留席而非与全局取 min,单文档吞吐恢复。

### 第三阶段（可后置）
9. **F-2 ES 流式镜像** — ES 写与向量写同节奏流式落库,降低大文档内存尖刺与总时长。
10. **F-3' 旧版向量孤儿 GC** — 定期 job 扫非 `ready_ingest_version` 段清理,回收空间。
11. **F-11 `workerId` 独立列** — 多实例运维可视化与一键释放。
12. **F-12/F-13/F-15/F-16** — 注释、命名、轻微竞用等可读性微调,随手处理。

### F-6 完整方案示意（embedding 批次级重试 + 整文档退避）

```
embedBatch(segments, ctx):
  // 批次级：瞬时错误在这里重试,不升级为文档失败
  retry { embedAll(segments) }  // Resilience4j, 3 次, 指数退避, 区分 429/超时 vs 5xx
  
runEmbeddingPipeline 抛出(批次重试耗尽) → failJob:
  // 文档级：重试也要退避,不是马上重跑
  lease_until = now + backoff(attemptCount): 5s → 30s → 120s

processCandidate:
  if ex instanceof NonRetryableIngestException:  // 超限/格式错
      → 直接终态 FAILED(不 RETRY_WAITING)
  else:
      → failJob(走重试)
```

这样把"瞬时错误(限流/网络)"挡在批次级,"不可重试错误(超限/格式)"挡在文档级直接失败,"重试本身"做指数退避,三层都到位。

---

## 8. 复核与限制说明

- 本审查基于 `git log -3`(截至 `ddba9d8`)的工作树状态,以及已读源码:`DocumentPreprocessingService`、`DocumentIngestJobService`、`EmbeddingStoreIngestorUtils`、`AsyncConfig`、`RagConfiguration`、`DocumentIngestJobMapper`、`ThrottledProgressReporter`、`VectorBatchAccumulator`、`IngestionMetrics/RunContext`、`BlockingRejectedExecutionHandler`、`PgVectorDataSourceHolder`、`DocumentIngestionProperties`。
- **未深入验证**:`ElasticsearchChunkIndexService.indexSegments` 的内部实现(本次审查只确认了它接全量 segments 的外部契约);`RagConfiguration` 对检索侧的细节调整未覆盖。
- **F-3 已撤回**:经源码核对,`deleteEmbeddingsByVersion` 确为 PgVector + ES 双删,初读疑虑不成立。
- **环境相关假设**:F-8 的 `RETURNING` 用法依赖具体 DB(MySQL 不支持,PostgreSQL 支持),落地前需确认 `document_ingest_job` 所在库类型;若在 MySQL,退而用 `FOR UPDATE SKIP LOCKED` 包短事务方案即可。
