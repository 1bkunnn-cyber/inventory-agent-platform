# 库存助手的运行与验收

运行时位于物资服务的 `org.mms.ai` 包。先对合成库执行 [V6](../demo/V6__agent.sql)。每轮生成一个 UUID，按用户、角色范围和会话隔离。一个会话只继承最近一轮的结构化上下文，如物资编号。请在前一轮完成后追问，避免同时发起的两轮读到不同上下文。

## 执行路径

1. 控制器在请求线程上调用 CurrentUser，异步线程只接收用户 ID 和主管标志。每次调用工具前重新查用户角色。数据库快照保存问题、参数、证据和结果。请求头、模型密钥、模型原始响应都不入库。输入过滤常见令牌格式，无法识别所有敏感文本，只可使用合成演示数据。
2. 业务工具根据提问和上下文生成候选。默认 `offline` 使用规则，配置模型后可由模型在候选内选择工具。工具名必须已注册，参数取自服务端候选。拒绝匹配高风险模式的提问时记录 `guard-v1`。真正限制写操作的是工具白名单及独立的确认接口。
3. 每轮至多一次模型请求、六个工具调用，单进程最多八轮同时执行。模型连接上限 3 秒，请求上限 15 秒，工具前后检查 25 秒总预算。阻塞中的 JDBC 查询可能继续运行。读取超过 30 秒未更新的任务时将其视为失败。取消通过数据库版本阻止旧线程写回，同时尝试中断本机任务。
4. 工具返回可展示的答案与结构化证据。模型看不到工具执行结果。草稿确认锁定任务行，在同一事务中以 `agent-{runId}` 调用 ApplicationSubmission 并保存申请编号。重复确认返回相同编号，后续审核沿用原流程。
5. 恢复会用同一任务 ID 重新执行只读查询并替换该轮轨迹，数据可能随库存变化。历史记录保存每轮最新快照，未实现不可变审计日志或自动清理。

## 模型开关

仅在隔离的演示环境设置以下环境变量后重启物资服务。开启后用户问题和候选参数将发送给指定服务，请确认端点可信。

|变量|用途|
|---|---|
|MMS_AI_SYNTHETIC|设为 true 表示操作者确认只使用合成数据。默认关闭模型调用|
|MMS_AI_URL|完整 Chat Completions URL，要求 HTTPS，本机回环可用 HTTP|
|MMS_AI_MODEL|兼容工具调用的模型名|
|MMS_AI_KEY|可选 Bearer 密钥|
|MMS_AI_USD_PER_MILLION|每百万总 token 的美元单价，默认为 0，表示不估价|

`openai` 表示采用兼容接口返回的工具选择。超时、模型未选择工具、未授权工具或参数冲突时记录 `fallback` 并执行本地规则。无候选时直接离线澄清。记录 `model`、`promptVersion`、`durationMs` 及响应上报的 `usage.total_tokens`。未上报时 tokens 为 0。estimatedUsd 仅在有用量和单价时计算，忽略输入与输出价差。超时的请求仍可能被计费。

使用 local-qwen3 时，若候选工具名唯一，采用 JSON Schema 限制输出为当前角色可选的工具名，输出预算 64 Token。Java 再次检查工具名并 从候选中绑定参数。缺少明确物资时由工具追问，不推测编号。当用户没有任何候选工具的权限时，规划器不请求模型，运行时在执行工具前拒绝调用。启用模型时此路径记录为 offline / acl-v1。评测中的 openai 表示兼容协议，实际推理可以完全在本机完成。

完整模型验收命令如下。先在隔离库启动 ./demo/start.ps1 -Verify -LocalModel -Monitor。348 个用例包含 36 次多轮上下文初始化，合计 384 轮。正常业务 300 轮需由模型选工具，其余为 36 次权限拒绝和 48 次安全规则拦截。禁止使用展示库执行批量测试。

~~~powershell
python ai/eval/run.py --base http://127.0.0.1:19999/api --require-model --output logs/portfolio/model-final.json
~~~

## API

经网关携带登录 Bearer 令牌。路径均相对 `/api/ai/runs`，响应直接返回 JSON。

|请求|行为|
|---|---|
|POST 根路径|发送 `{"message":"查询物资 #2 的库存"}`，追问时补充返回的 conversationId|
|GET 根路径|最近 50 轮，按创建时间倒序|
|GET /{id}|读取本轮最新快照|
|GET /{id}/events|SSE 的 run 事件发送快照，终态关闭。断线重新连接获取最新状态。短任务可能只收到终态|
|POST /{id}/cancel|取消 RUNNING 或 WAITING_CONFIRMATION|
|POST /{id}/resume|恢复 CANCELLED 或 FAILED|
|POST /{id}/confirm|确认 WAITING_CONFIRMATION，重复确认返回 CONFIRMED。只读取已保存的草稿|

运行指标可按 Micrometer 名称查询 `mms.agent.plans`、`mms.agent.tokens`、`mms.agent.estimated.usd`、`mms.agent.tool`、`mms.agent.run`、`mms.agent.cancel` 和 `mms.agent.confirm`。按模式、工具名或状态分组，避免把用户与会话 ID 作为标签。

## 独立测试

在 material-management-system-app 目录运行以下命令。

~~~powershell
mvn -pl mms-material-service -am test '-Dtest=AgentRuntimeTest' '-Dsurefire.failIfNoSpecifiedTests=false'
~~~

测试用 H2 加载同一份 V6，使用事务并发确认和模拟的 ApplicationSubmission 验证调用次数。回环 HTTP 替身返回有效选择和篡改编号两类响应，验证用量、费用和回退。真实模型效果、网关 SSE 和 MySQL 申请写入需另做端到端验收。
