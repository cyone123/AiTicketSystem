# 工单状态机轻量企业版设计

日期：2026-06-08

## 背景

当前工单模块已经具备创建、列表、详情、回复、解决、取消等基础能力，但状态流转主要依赖直接更新 `ticket.status`：

- 状态常量为 `1 待处理`、`2 处理中/已受理`、`3 已完成`、`4 已取消`。
- `GET /ticket/resolve` 和 `GET /ticket/cancel` 可直接改状态。
- 回复逻辑会覆盖同一工单的回复记录，并直接把状态置为 `2`。
- 创建工单未由后端统一设置默认状态，用户身份也主要来自前端传参。

这些做法适合原型阶段，但在企业场景下会带来非法流转、多人并发处理、责任人不清、处理历史缺失和审计困难等问题。

## 目标

第一版实现轻量企业级状态机：

- 用明确的状态和动作约束工单生命周期。
- 支持管理员领取/分派，记录当前处理人。
- 支持多条回复记录，形成处理过程。
- 支持状态流转历史，满足审计和排查需要。
- 管理员解决后直接关闭工单，不引入员工确认关闭和重开。
- 保持当前 Spring Boot、MyBatis-Plus、Vue 3、Element Plus 架构，不引入重型流程引擎。

## 非目标

第一版不做以下能力：

- SLA 计时、超时扫描、自动升级。
- 员工确认关闭、员工重开。
- 多团队队列、审批流、可配置工作流。
- 通知中心、邮件、短信、站内信。
- 后台配置状态、动作和角色策略。

这些能力可以在状态机服务和流转历史稳定后逐步扩展。

## 推荐方案

采用 `Enum + Service Guard`：

- Java 枚举定义状态和动作。
- `TicketWorkflowService` 作为唯一状态修改入口。
- 工作流服务集中校验当前状态、操作者、处理人、终态限制。
- 每次成功动作同时更新 `ticket` 主表并写入 `ticket_status_history`。

不建议第一版引入 Spring Statemachine 或数据库可配置流程。当前状态数量少，使用业务服务表达规则更清晰，也更贴合现有代码。

## 状态定义

建议保留数据库整数值，后端用枚举承载语义：

| 状态 | 建议值 | 含义 | 是否终态 |
| --- | --- | --- | --- |
| `NEW` | `1` | 待受理，员工新建后的默认状态 | 否 |
| `ASSIGNED` | `2` | 已分派，已有处理人 | 否 |
| `IN_PROGRESS` | `3` | 处理中，处理人已回复或开始处理 | 否 |
| `CLOSED` | `4` | 已关闭，管理员已解决 | 是 |
| `CANCELLED` | `5` | 已取消，员工取消或管理员作废 | 是 |

现有 `3 已完成` 和 `4 已取消` 需要迁移为新语义。若项目已有数据，可在迁移脚本中将旧 `3` 映射为 `CLOSED=4`，旧 `4` 映射为 `CANCELLED=5`。如果没有历史数据，可直接调整常量。

## 动作定义

| 动作 | 来源状态 | 目标状态 | 操作者 | 说明 |
| --- | --- | --- | --- | --- |
| `CREATE` | 无 | `NEW` | 员工 | 创建工单，后端从登录上下文取用户 |
| `ASSIGN` | `NEW` | `ASSIGNED` | 管理员 | 分派给处理人，写入 `assigneeId` |
| `REASSIGN` | `ASSIGNED`、`IN_PROGRESS` | 原状态不变 | 管理员 | 更换处理人 |
| `REPLY` | `ASSIGNED` | `IN_PROGRESS` | 当前处理人 | 保存回复，首次回复进入处理中 |
| `REPLY` | `IN_PROGRESS` | `IN_PROGRESS` | 当前处理人 | 继续保存回复 |
| `RESOLVE` | `ASSIGNED`、`IN_PROGRESS` | `CLOSED` | 管理员 | 管理员解决即关闭 |
| `CANCEL` | `NEW`、`ASSIGNED`、`IN_PROGRESS` | `CANCELLED` | 员工本人或管理员 | 员工只能取消自己的工单 |

终态规则：`CLOSED` 和 `CANCELLED` 不允许回复、分派、转派、解决或取消。

## 数据模型

### ticket 主表

在现有字段基础上补充：

- `assignee_id bigint null`：当前处理人。
- `assigned_at datetime null`：最近分派时间。
- `update_time datetime null`：最近更新时间。
- `closed_at datetime null`：关闭时间。
- `cancelled_at datetime null`：取消时间。
- `version int not null default 0`：用于乐观锁，第一版采用该字段处理并发状态变更。

列表查询仍主要依赖 `ticket` 主表，便于按 `user_id`、`assignee_id`、`status` 和标题搜索。

### ticket_reply

从“每个工单覆盖一条回复”改为“每次回复新增一条记录”：

- `id`
- `ticket_id`
- `user_id`
- `reply_content`
- `create_time`

详情页返回回复列表，前端以时间线展示。若第一阶段前端先简化，也可以展示最后一条回复，同时后端先保存完整历史。

### ticket_status_history

新增状态流转历史表：

- `id`
- `ticket_id`
- `from_status`
- `to_status`
- `action`
- `operator_id`
- `operator_role`
- `assignee_id`
- `reason`
- `create_time`

每个动作成功后必须写一条历史。`CREATE` 的 `from_status` 可为空，`REASSIGN` 的 `from_status` 和 `to_status` 可相同。

## 后端设计

### 枚举

新增 `TicketStatus`：

- 负责整数值和业务语义互转。
- 提供 `isTerminal()`。
- 对未知状态抛出明确业务异常。

新增 `TicketAction`：

- 定义 `CREATE`、`ASSIGN`、`REASSIGN`、`REPLY`、`RESOLVE`、`CANCEL`。

### TicketWorkflowService

这是唯一允许改变工单状态的服务，职责包括：

- 加载当前工单。
- 校验状态是否允许动作。
- 校验操作者角色和身份。
- 校验处理人是否存在或是否匹配。
- 使用事务更新 `ticket`。
- 写入 `ticket_status_history`。
- 使用 `version` 乐观锁防止并发覆盖，并在关键状态变更中附加当前状态条件。

建议公开方法：

- `create(NewTicketDTO dto, Long operatorId)`
- `assign(Long ticketId, Long assigneeId, Long operatorId, String reason)`
- `reassign(Long ticketId, Long assigneeId, Long operatorId, String reason)`
- `reply(Long ticketId, String content, Long operatorId)`
- `resolve(Long ticketId, Long operatorId, String reason)`
- `cancel(Long ticketId, Long operatorId, String reason)`

### TicketServiceImpl

继续负责创建、列表、详情等查询型能力，但创建工单时应委托工作流服务：

- 不信任前端传入的 `userId`。
- 从 `BaseContext` 读取当前用户。
- 默认状态为 `NEW`。

列表查询建议支持：

- 员工查看自己的工单。
- 管理员查看全部工单。
- 管理员按 `assigneeId` 查看自己处理或指定处理人的工单。
- 按 `status` 和 `searchQuery` 过滤。

### TicketReplyServiceImpl

回复时不再覆盖旧回复：

- 每次新增一条 `ticket_reply`。
- 通过 `TicketWorkflowService.reply(...)` 推动状态流转。
- 已关闭或已取消工单拒绝回复。
- 未分派工单拒绝回复。

### Controller 接口

建议新增或调整为动作式 `POST` 接口：

- `POST /ticket/new`
- `POST /ticket/{id}/assign`
- `POST /ticket/{id}/reassign`
- `POST /ticket/{id}/reply`
- `POST /ticket/{id}/resolve`
- `POST /ticket/{id}/cancel`
- `GET /ticket/detail?ticketId=`
- `POST /ticket/listByUser`

当前 `GET /ticket/resolve` 和 `GET /ticket/cancel` 可短期保留兼容，但前端应改用 `POST`。改变数据的接口不应长期使用 `GET`。

## 前端设计

### 管理员工单管理页

列表增加：

- 当前处理人。
- 状态筛选。
- 当前用户相关筛选，如“我处理的”。

操作按钮按状态展示：

- `NEW`：分派、领取、取消。
- `ASSIGNED`：转派、回复、关闭、取消。
- `IN_PROGRESS`：转派、回复、关闭、取消。
- `CLOSED`、`CANCELLED`：只允许查看。

详情弹窗展示：

- 工单基础信息。
- 当前状态、处理人、关键时间。
- 回复时间线。
- 状态流转历史。

### 员工我的工单页

员工侧展示：

- 当前状态。
- 当前处理人。
- 回复时间线。
- 状态历史的精简版本。

员工可操作：

- `NEW`、`ASSIGNED`、`IN_PROGRESS` 可取消自己的工单。
- `CLOSED`、`CANCELLED` 只读。

第一版不提供员工确认关闭和重开。

## 错误处理

后端应返回明确业务错误：

- 已关闭工单不可回复。
- 已取消工单不可分派。
- 未分派工单请先分派处理人。
- 只有当前处理人可以回复。
- 员工只能取消自己的工单。
- 工单状态已变化，请刷新后重试。

权限错误建议使用 403 或项目现有统一业务错误格式。非法状态流转建议返回业务错误码和可读消息，方便前端提示。

## 并发策略

第一版采用 `version` 乐观锁：

- 在 `ticket` 增加 `version` 字段。
- 更新时带版本条件，如 `where id = ? and version = ?`。
- 关键状态变更同时带当前状态条件，如 `where id = ? and version = ? and status = ?`。

如果更新影响行数为 0，说明工单已被其他人操作，应返回“工单状态已变化，请刷新后重试”。

## 测试计划

### 单元测试

覆盖状态矩阵：

- `NEW -> ASSIGNED` 合法。
- `ASSIGNED -> IN_PROGRESS` 合法。
- `IN_PROGRESS -> CLOSED` 合法。
- 未分派回复非法。
- 终态后任何修改非法。
- 员工取消他人工单非法。

### 服务测试

覆盖主要业务路径：

- 创建工单默认 `NEW`。
- 分派写入 `assigneeId` 和历史。
- 回复新增 `ticket_reply`，首次回复进入 `IN_PROGRESS`。
- 管理员关闭后不可再回复。
- 员工取消自己的未终态工单。
- 并发状态变更失败时返回可理解错误。

### 前端验证

覆盖页面行为：

- 不同状态展示不同按钮。
- 已关闭和已取消只读。
- 回复时间线按时间排序。
- 非法操作错误提示清晰。

## 迁移与发布

建议按以下顺序落地：

1. 新增枚举、历史实体、Mapper、DTO 和数据库迁移。
2. 新增 `TicketWorkflowService`，并把创建、回复、解决、取消迁入工作流服务。
3. 改造详情接口，返回回复列表和状态历史。
4. 改造管理员和员工前端页面。
5. 保留旧接口短期兼容，前端切换完成后再删除旧 `GET` 动作接口。

如果已有生产数据，先执行状态值迁移；如果当前无重要历史数据，可直接调整状态常量并清理测试数据。

## 验收标准

- 所有状态修改都经过 `TicketWorkflowService`。
- 工单创建后状态为 `NEW`，用户身份来自登录上下文。
- 管理员可分派和转派，工单记录当前处理人。
- 回复不会覆盖旧记录，详情页可看到回复时间线。
- 每次创建、分派、转派、回复、关闭、取消都有状态历史。
- 终态工单不能继续修改。
- 前端按钮与后端状态规则一致。
- 并发状态变更不会静默覆盖。
