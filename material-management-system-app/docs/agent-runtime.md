# FlowMind 能力插件

共享模块 mms-common 的 org.mms.agent.AgentRuntime<R> 只依赖 JDK。业务模块实现 Plugin<R>，返回包含名称、前置能力、权限集合和 Handler<R> 的 Ability。宿主显式传入插件列表，按请求绑定身份和服务。名称在所有模块间唯一，插件注册顺序不影响依赖解析。

TeamExperts 将库存和采购能力、TicketPlugin 工单能力以及复核插件组合起来。新增目标时在 objectives 中选择能力并将插件加入构造列表，同时更新对外目录。TeamRuntime 持久化 id、tool、after，TeamWorker 仍负责领取、超时、重试和结果保存。

compile(targets, grants, budget, reuse, suffix, terminal) 按目标顺序深度优先去重，检查可达依赖中的环、缺失能力和权限。budget 统计全部可达节点，包括复用节点和可选末节点。传 null 可省略末节点，否则它读取全部前序证据。Team 每轮上限为 10 个节点。

reuse 由宿主从同一任务已完成的结果中选择。复用节点沿用原名，其余节点追加 suffix。编译仍检查复用节点及其依赖。Plan.execute 校验当前权限、完整步骤和证据键集合。宿主负责按任务隔离、校验证据内容和时效，并确保执行幂等。采购第二轮沿用已完成的领用和可选流水结果，重新查询库存、在途和制度。

AgentRuntimeTest 覆盖跨插件依赖、权限撤销、预算、复用、伪造步骤和非法图。TeamExpertsTest 覆盖真实业务适配器。

## 租户只读组合工具

管理员可在运行中发布组合工具。以下路径以 `/api/flow/studio/{tenant}/teams` 为前缀。

1. 向 `POST /registry` 提交 `{"tool":"custom_day2","requires":["inventory","backlog"]}`。仅接受这两个字段。名称须匹配 `custom_[a-z][a-z0-9_]{0,23}`。依赖按顺序汇总，至少一项且不可重复。白名单包含 inventory、inbound、consumption、backlog、ledger、audit。后两项会让整个组合仅限管理员运行。禁止嵌套组合、上传代码或指定外部地址。
2. 成员可通过 `GET /registry` 查看本租户各版本的 version、active、adminOnly 和定义。`GET /capabilities` 仅追加生效中的组合。管理员再次发布同名定义会自动替换当前版本。
3. 向团队根路径 POST 提交 `{"scenario":"DISCOVERY","tool":"custom_day2","version":1,"goal":"今日巡检","resourceId":5,"requestKey":"check-001"}`。请使用当前租户真实库存 ID。仅选择 backlog 时可省略 resourceId。服务端固化定义，按当前成员权限执行内置查询。组合节点汇总摘要、证据和复核标志，不生成采购草稿。快照仅固定工具定义，业务数据在执行时读取。
4. 管理员调用 `POST /registry/custom_day2/1/disable` 停用当前版本。停用不会恢复更早版本。过期版本创建新任务返回 409。已创建任务继续执行，同一用户在相同可见范围下重放原请求可取回原任务。

版本和停用记录追加到 V9 的 fm_definition，分别使用 team_tool 和 team_off 分类。发布、停用及绑定版本时锁定 flow_tenant 对应行，保证并发发布逐次分配版本。无需新增表。运行 `python ops/registry_smoke.py` 可在本地一次性演示环境验证跨租户隔离、权限、并发发布、停用和快照重放。
