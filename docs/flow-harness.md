# FlowMind 执行器与模型路由

## 会话与恢复

向 `POST /api/ai/runs` 发送问题。浏览历史时带上所选轮次，例如
`{"message":"它的库存呢","conversationId":"…","parentRunId":"…"}`。
只传 parentRunId 会继承对应会话。只传 conversationId 的旧客户端沿用最近一轮。
跨账号、角色或会话返回 404，未完成、失败或取消的父轮返回 409。
查询指定流水可用“物资 #2 流水 #7”。主管权限下会核对流水归属并按流水主键查询，跳过最近五条限制。

每个任务至多尝试三次。恢复会从父轮上下文重新执行只读查询，重新计算草稿，避免沿用过期库存。
`attempt` 为当前序号，`steps` 为本次步骤，`attempts` 保留之前的状态、耗时、模型、用量和步骤。
V8 的 MySQL 视图 ai_run_audit 从同一版本快照读取记录，包含业务数据，应限制数据库访问。
该视图随快照更新，不提供防篡改存档。每次最多六步，时间上限 25 秒，在步骤边界检查；
模型报告累计超过 8192 tokens 时停止工具调用。服务中断 30 秒后查询可识别超时。
取消通过版本号阻止旧线程写回。仅人工确认端点可提交申请。

## 注册和观察

将 AgentTools 实现注册为 Spring Bean。specs 定义名称和权限，plan 根据本地数据绑定参数，
execute 校验参数并返回证据，observe 根据结果追加只读调用。例如补货发现账差后自动核查流水。
重复调用、超限和观察阶段追加草稿会中止执行。每步重新检查角色。
工具需自行执行参数和数据范围校验，并限制外部调用超时。

## 模型配置

仅合成环境启用 MMS_AI_SYNTHETIC=true。MMS_AI_URL、MMS_AI_MODEL、MMS_AI_KEY 指定主服务，
MMS_AI_BACKUP_URL、MMS_AI_BACKUP_MODEL、MMS_AI_BACKUP_KEY 指定备用服务。URL 使用完整的
OpenAI 兼容聊天端点，允许 HTTPS 或回环 HTTP。默认每用户每分钟 120 次请求，可设置 MMS_AI_RPM。
备用调用也消耗额度，MySQL 按数据库时间记录所有副本共享的分钟额度，重启实例保留计数。供应商异常或非法选择会尝试备用，再回到本地规则。
ModelGateway.choose 使用 JSON Schema 从已授权动作中选择一个，离线或失败时取首项，调用方应提供安全默认值，
并在执行前独立完成鉴权与确认。供应商会收到问题和候选数据。

普通单候选查询默认走本地。MMS_AI_ALWAYS=true 或请求 forceModel=true 可要求尝试模型，权限检查仍优先。
在隔离验收库运行 `python ai/eval/run.py`，追加 `--require-model` 会强制尝试模型并拒绝降级结果。
