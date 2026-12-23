# 采购团队运行时

按顺序执行至 demo/V15__fair.sql 后，所有材料服务副本共享 MySQL 中的团队任务、节点租约、消息和轮转游标。每个副本最多同时执行四个团队节点。服务端从目标与权限确定专家图，客户端不能提交节点或工具。

## 租户队列

各副本应使用相同的 `studio.team.queue-limit`，默认 64，须为正整数。租户成员可访问 `GET /api/flow/studio/{tenant}/teams/queue`，返回如 `{"running":3,"limit":64}`。running 汇总所有成员的 RUNNING 团队，包括排队、执行和重试中的团队，等待人工确认即释放名额。

创建事务先锁定本租户的 fm_team_admission 行。新请求超限时事务回滚，返回 HTTP 429、`Retry-After: 1` 和 `{"code":"TEAM_QUEUE_FULL"}`。客户端可保留原键，至少等待一秒再退避重试。满载时已接受的相同请求仍能重放，同键参数冲突仍为 409。

领取事务用 SKIP LOCKED 竞争 fm_team_cursor 单行锁。从上次租户 ID 的下一位开始循环选择有就绪节点、过期租约或到期团队的租户，在租户内优先处理截止时间最早的团队。每轮最多领一个节点，父记录忙时让出本轮。事务提交后才执行专家。公平性按领取机会衡量，各节点耗时可能不同。游标会串行化领取，候选查询仍需检查活跃团队，大规模部署前应压测。

按副本汇总 Prometheus 的 `flowmind_team_claims_total`（kind 为 initial 或 retry，后者含租约接管）与 `flowmind_team_rejected_total`（超限次数）。指标按事件创建，不含租户 ID。仅在隔离演示库运行 `python ops/fair_smoke.py`，本地 MySQL 加 `--local-db`。脚本创建两个测试租户，注入满载队列和同时就绪的任务，检查重放、冲突、拒绝回滚、恢复及前六次领取顺序。

## 接口与权限

以 /api/flow/studio/{tenant}/teams 为前缀，需要登录并具有该租户成员资格。

- POST 创建团队，示例请求为 `{"requestKey":"check-001","goal":"采购耗材并核账","resourceId":1,"quantity":10,"unitPriceCents":100,"budgetCents":600}`。数量是总需求，金额以分计。相同租户和用户的相同请求键可重放，参数或可见范围已变返回 409。
- GET 获取最近 20 项，GET /{id} 返回详情。只展示本人且角色、组织和制度版本仍匹配的记录。查看 tasks 的 after、attempt、worker、result 和 error 定位节点，按 messages 的 seq 读取消息。序号在全库分配，单个团队内可有间隔。
- POST /{id}/cancel 可取消 RUNNING 或 WAITING_CONFIRMATION，重复调用返回同一终态。已发出的只读请求可能继续运行，取消事务将未结束节点置为 CANCELLED，晚到的结果无法提交。
- POST /{id}/confirm 仅接受 WAITING_CONFIRMATION。锁定团队和资源后复核可见范围、可用库存、待审单、已批在途、净数量和预算。FlowService.create 与 CONFIRMED、orderId 在一个事务内提交，重放返回同一采购单。确认后仍须按采购单流程审批和收货。NEEDS_REVIEW 和 FAILED 需解决问题后用新键重新提交。

## 调度与恢复

fm_team 保留输入、权限快照、预算进度和终态。fm_team_task 中每个节点有独立的 epoch、owner_id、ready_at。调度器用 FOR UPDATE SKIP LOCKED 短暂锁定团队，领取一个就绪或租约超时的节点，提交后在锁外调用专家。每次领取增加 epoch，租约 45 秒，每 15 秒最多续约三次。超时、服务不可用或执行异常最多尝试三次，失败重试分别等待 2 秒和 4 秒。HTTP 4xx 中只有 408、429 可以重试。

提交时先锁团队，重新检查权限、节点状态、执行者、epoch 和到期时间，再原子保存结果、fm_team_message 消息并释放依赖就绪的节点。领取方读取直接前驱的持久化结果作为输入，EVIDENCE 消息是相应证据的摘要。任务可能重复执行，只有当前租约能提交。专家只读，外部模型调用可能重复计费。

总执行时间 180 秒，规划节点之外最多 12 个专家节点，最多补查一轮。超时终止，累计已提交结果的模型用量超过 24000 token 转人工复核。计数在返回结果时更新，不能硬性限制模型提供商账单，也不包含失去租约的调用。采购预算另按净采购数量与单价独立校验。

## 验证

仅在隔离的演示环境使用离线决策运行 `python ops/team_smoke.py`。脚本创建新租户，检查缺制度重规划、历史隔离、并发请求重放、超预算拦截、取消、并发确认及过期草稿拒绝。

- 本地演示数据库使用 `--local-db`，通过 demo/db.py 注入过期节点，检查接管消息。
- Compose 启动两个材料服务副本后使用 `--pause-replica`。脚本在测试库短暂写锁 flow_resource，暂停持有库存租约的副本，等待另一副本接管，恢复后验证节点与消息保持不变。此模式会暂停容器并阻塞其他库存请求，请勿在共享环境执行。
