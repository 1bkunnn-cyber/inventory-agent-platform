# FlowMind 能力插件

共享模块 mms-common 的 org.mms.agent.AgentRuntime<R> 只依赖 JDK。业务模块实现 Plugin<R>，返回包含名称、前置能力、权限集合和 Handler<R> 的 Ability。宿主显式传入插件列表，按请求绑定身份和服务。名称在所有模块间唯一，插件注册顺序不影响依赖解析。

TeamExperts 将库存和采购能力、TicketPlugin 工单能力以及复核插件组合起来。新增目标时在 objectives 中选择能力并将插件加入构造列表，同时更新对外目录。TeamRuntime 持久化 id、tool、after，TeamWorker 仍负责领取、超时、重试和结果保存。

compile(targets, grants, budget, reuse, suffix, terminal) 按目标顺序深度优先去重，检查可达依赖中的环、缺失能力和权限。budget 统计全部可达节点，包括复用节点和可选末节点。传 null 可省略末节点，否则它读取全部前序证据。Team 每轮上限为 10 个节点。

reuse 由宿主从同一任务已完成的结果中选择。复用节点沿用原名，其余节点追加 suffix。编译仍检查复用节点及其依赖。Plan.execute 校验当前权限、完整步骤和证据键集合。宿主负责按任务隔离、校验证据内容和时效，并确保执行幂等。采购第二轮沿用已完成的领用和可选流水结果，重新查询库存、在途和制度。

AgentRuntimeTest 覆盖跨插件依赖、权限撤销、预算、复用、伪造步骤和非法图。TeamExpertsTest 覆盖真实业务适配器。
