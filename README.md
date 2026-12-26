# FlowMind · 企业资源与服务工作流平台

[![持续集成](https://github.com/1bkunnn-cyber/inventory-agent-platform/actions/workflows/verify.yml/badge.svg?branch=main)](https://github.com/1bkunnn-cyber/inventory-agent-platform/actions/workflows/verify.yml)

FlowMind 帮助团队管理物资领用、实物盘点、采购、会议室预约和服务工单。员工发起申请，主管分批发放，另一位管理员复核盘点差异。Agent Studio 将制度检索和业务查询编排成可执行的流程，生成的单据草稿需本人确认。

[业务与故障演示](docs/business-demo.md) · [团队试用](docs/deploy-v21.md) · [源码验包](docs/release-v21.md) · [Agent 评测](docs/agent-value.md) · [架构决策](docs/flowmind/design.md)

## V24 · 从出库趋势追到业务单据

![库存风险和逐日出库趋势，使用本地浏览器测试数据](docs/analysis-v24.png)

在示范中心，用审核员账号打开「库存分析」，点击有出库量的柱形，或用左右键选择日期。点「查看当日出库单」可核对当天已通过的单据。切换到「近 7 天」只改变趋势图，风险筛选只改变补货清单。点「查看台账」可按物资编号回查库存。

服务端在同一只读事务内计算风险分布、每日合计与当前页，最多返回 20 行物资。时间窗为查询时刻向前 30 天，按自然日拆分为 31 个日期，首尾可能不足一天。明细查询沿用时间边界、仓库和物资关键词，后续审批可能改变结果。审核员看全局，管理员只统计本人出库，员工无分析权限。跨品类数量相加只用于观察出库活动，不代表销售额或库存价值。

![消息中心，使用合成审批单据](docs/inbox-v24.png)

员工提交领用后，审核员点顶栏铃铛，选中通知并核对库存。审批后待办移出，申请人可查看结果。入库、出库也走同一入口，领用产生的自动出库不会重复提醒。通知来自示范中心的当前单据状态，不涵盖其他租户的协同中心。前台每分钟刷新，也可手动刷新；打开消息和标记已读都不会代替审批。已读标记按账号保存在当前浏览器，最多 500 条。

实现与验证可查阅 [分析 SQL](material-management-system-app/mms-material-service/src/main/java/org/mms/controller/InventoryReportController.java)、[通知查询](material-management-system-app/mms-material-service/src/main/java/org/mms/repository/InventoryInbox.java) 和 [容器浏览器验收](material-management-system-vue/tests/container.mjs)。

### 库存与审批操作

1. 打开「库存台账」，按名称或编号查找物资，在库存对账中勾选「只看差异」，通过流水回查来源。
2. 打开「库存分析」，选择仓库和风险等级。将目标覆盖从 30 天改为 14 天，观察建议补货量变化。该操作不会创建采购单。
3. 在「领用申请」中核对申请量和预计余额。此处为示范中心的单步审批，分批发放与余量取消请进入「协同中心」。
4. 在 Agent Studio 查看工作流画布、执行进度和调查证据，核对草稿后再确认提交。

在 `material-management-system-vue` 下运行 `npm ci` 和 `npm test` 复验桌面与手机视口。截图使用合成数据，真实接口联调由容器任务执行。

![协同中心主管视图，使用本地测试数据展示分批发放进度](docs/flow-v22.png)

## V22 · 从一张领用单验证库存一致性

| 场景 | 可以独立验证的结果 | 复验入口 |
| --- | --- | --- |
| 发货成功后断网 | 只读回执可确认提交。原请求重放不重复扣库，同一请求号改数量返回 409 | [断连与跨实例恢复](ops/recovery_probe.py) |
| 盘点期间继续发货 | 旧盘点失效。期初 40、发出 3、盘亏 2，复核后库存 35，领用记录仍为 3 | [并发审批与事务回滚](ops/count_probe.py) |
| 数据库写入失败 | 由告警定位复核日志，点击 Trace ID 追到 JDBC。成功重试后核对恢复通知 | [告警联动](docs/trace-alerts.md) · [访问隔离与留存](docs/trace-storage.md) |
| 自定义工作流 | 拖线编排依赖，检查循环与草稿位置，发布后查看执行记录 | [画布](material-management-system-vue/src/views/WorkflowMap.vue) · [执行机制](docs/flow-harness.md) |

主分支徽章对应 [GitHub Actions](.github/workflows/verify.yml) 的构建、测试及容器验收。上表中的断网、盘点故障注入和完整追踪栈另在 Windows 隔离环境运行，使用合成数据。复现命令与预期输出见[实操手册](docs/business-demo.md)。盲盘录数页隐藏账面数量，已有台账权限仍然有效。

## 快速开始

**团队试用**请先按[试用部署指南](docs/deploy-v21.md)创建独立项目和空卷，通过[邀请码](docs/flow-v19.md)注册。下方命令会加载公开账号和示例数据，仅供本机演示。

解压经过校验的源码包，准备 Python 3.10+ 和 Docker Compose v2.24+，在独立演示环境执行以下命令。首次构建需要联网。无需下载大模型。

```sh
python ops/deliver.py up
python ops/deliver.py accept
```

访问 [本机工作台](http://127.0.0.1:25173/login)，在两个浏览器会话中分别登录 `staff` 和 `manager`，演示密码均为 `Demo2026!`。验收会写入独立演示租户。结束后运行 `python ops/deliver.py stop`，保留数据卷。

**已有数据卷**先停写并备份。V21 升级需执行 [V22 盘点迁移](demo/V22__count.sql)，有盘点历史时[降级保护](demo/U22__count.sql)会拒绝删除数据。升级旧版本请先按下文补齐前置迁移。

## 技术与验收索引

Java 21 · Spring Boot · Spring Cloud Gateway · MySQL · Redis · Nacos · Vue 3 · Vue Flow · Dagre · MCP · pgvector

- **业务与数据**　[分批履约](docs/flow-v18.md) · [团队授权](docs/flow-v19.md) · [分页与异步恢复](docs/flow-v20.md) · [数据库灾备](docs/flow-v21.md)
- **运行与维护**　[服务排障](docs/service-health.md) · [交付与回退](docs/delivery.md) · [双副本切换](docs/deployment.md)

<details>
<summary>展开 Agent、调度、示范中心及本地开发说明</summary>


[动态工具库](material-management-system-app/docs/agent-runtime.md) · [跨业务评测](ai/eval/reviewer_extended.md) · [反馈规划与插件运行时](docs/flowmind/feedback-runtime.md) · [小模型与协作验收](docs/flowmind/small-model.md) · [采购协作与双模型验收](docs/flowmind/team-acceptance.md) · [演示与验收](docs/flowmind/acceptance.md) · [架构决策](docs/flowmind/design.md) · [业务与并发](docs/flow-domain.md) · [Agent 与 Harness](docs/flow-harness.md) · [前端操作](docs/flow-web.md)

[多智能体规划](docs/planning.md) · [分布式工作流](docs/flowmind/workers.md) · [租户知识索引](docs/tenant-rag.md) · [租户库存与迁移](docs/flowmind/v12.md)

## 多租户调度与外部工具

- [团队任务调度](docs/team-runtime.md)按租户轮转领取任务，默认每租户最多 64 个运行中团队。使用 `ops/fair_smoke.py` 在隔离环境复现满载重放与跨租户调度。
- [外部 MCP](docs/external-mcp.md)在团队工作台由租户管理员启用。独立 Python 服务提供运费报价和库存查询，均为模拟数据。Java 网关按工具名路由，每个租户分别授权。Compose 启动前将随机生成的 FLOW_MCP_WAREHOUSE_TOKEN 写入私有环境配置，未设置时仓库服务拒绝访问。Windows 本地启动前执行以下命令可启用示例服务。

```powershell
python -m venv logs/mcp-env
logs/mcp-env/Scripts/python.exe -m pip install -r ai/mcp/requirements.txt
./demo/start.ps1
```

已有 V14 的 Compose 数据卷需先备份数据库，按顺序在 portfolio 库执行 `demo/V15__fair.sql`、`demo/V16__mcp.sql`、`demo/V17__routes.sql`、`demo/V18__fulfillment.sql`、`demo/V19__access.sql`、`demo/V20__paging.sql` 和 `demo/V22__count.sql`。本地启动脚本自动迁移。使用 `python ops/external_mcp_smoke.py --base http://127.0.0.1:19999/api` 验证本地授权、发现、报价、仓库鉴权和审计。

[轻量决策实验](material-management-system-app/docs/planning-feedback.md)可用 `python ai/eval/planning_bandit.py` 复现。探索策略默认关闭。

## 示范中心库存模块

平台覆盖物资领用、审批出库、库存对账和低库存告警。员工可以通过对话查询库存、查阅操作手册并生成领用草稿。主管可以追查账差、查看流水证据和补货建议。提交申请需要本人确认，审批通过后才扣减库存。

[助手运行机制](docs/agent-runtime.md) · [工具与权限](docs/agent-tools.md) · [评测方法](ai/eval/README.md) · [工程设计与验收数据](docs/portfolio.md) · [MySQL 优化对照](docs/sql-performance.md) · [缓存与消息语义](docs/messaging.md) · [早期死锁复盘](docs/acceptance.md)

## Windows 示范中心演示

打开 [本机工作台](http://127.0.0.1:15173/login)。使用两个独立浏览器配置或一个隐私窗口，分别登录 staff 和 manager。合成账号密码均为 Demo2026!，仅用于本地演示。

1. 员工提交一份低库存物资申请。待审不预占，创建可用 Idempotency-Key 去重。
2. 管理员搜索申请原因并通过。申请人禁止自审。审批在同一事务中更新余额、生成出库单和流水。
3. 打开库存台账，查看流水、库存对账和历史告警。告警异步产生，显示消费时余额。
4. [运行监控](http://127.0.0.1:13000/d/mms-ops) 展示服务健康、P95、缓存、事件、连接池与 JVM 指标。

## Windows 本地启动

使用 PowerShell 7、JDK 21、Maven、Node.js 22、Python 3.11、MySQL 8.0.16 以上及 mysql 客户端。本机原有 Redis、Prometheus 和 Grafana 程序由脚本以独立端口运行。新机器可通过 MMS_REDIS_EXE 指定兼容的本地 Redis 程序，PROMETHEUS_HOME、GRAFANA_HOME 指定监控工具目录。Windows 旧版 Redis 仅供回环演示。没有这些本地程序时可使用下方容器方案。

首次在新机器上设置本地 MySQL 账号 MMS_DB_USER 和 MMS_DB_PASSWORD，需要对合成库建库和建表的权限。当前 Windows 用户的本机凭据已通过 DPAPI 保存在忽略目录，不随仓库分发。启动时生成临时 JWT 密钥，重启后重新登录。

~~~powershell
python -m pip install requests
pwsh -File demo/start.ps1 -Monitor
# 已启动时直接访问，不要重复启动。关闭时执行
pwsh -File demo/stop.ps1
~~~

默认展示库 mms_showcase_v2，验收库 mms_portfolio_v2。V2 已有的合成库会补齐 V3–V6。服务端口 18081、18082、18083、19999，Redis 16379，Prometheus 19090，Grafana 13000，前端 15173。省略 -Monitor 可不启监控。日志与本地数据位于 logs/portfolio。请勿把演示脚本用于原业务库。

## 库存助手

登录后打开 [助手工作台](http://127.0.0.1:15173/assistant)。先问「M-0004 库存是多少」，再问「补货建议」。员工可生成领用草稿，确认后进入待审，只有审批通过才扣库存。页面通过 SSE 显示任务状态，支持恢复、查看证据与历史。评测页展示打包时的离线快照。

默认使用规则规划。Windows x64 本地模型演示需 Python 3.11+、requests 和 Vulkan 驱动，在停服后执行以下命令。首次下载会校验 SHA-256，请保留 logs/llm 目录。

~~~powershell
python demo/fetch-model.py
./demo/start.ps1 -Monitor -LocalModel
~~~

本地 Qwen3 1.7B 通过工具调用选择服务端候选，Java 校验权限和参数并根据业务证据生成回答。模型异常会标记 fallback。只用合成数据。Windows 使用内存索引，Compose 使用 pgvector，均以 384 维中文特征哈希和词项匹配检索手册，未使用神经嵌入模型。可在 [Grafana](http://127.0.0.1:13000/d/mms-agent) 查看任务、工具、Token 和费用估算。

在 -Verify 验收库运行 node demo/assistant.cjs 和 python ai/smoke.py --base http://127.0.0.1:19999/api。后者会创建一条待审申请。MCP 客户端使用独立 Python 环境安装 ai/mcp/requirements.txt，以 stdio 启动 ai/mcp/warehouse.py，通过 MMS_SESSION_TOKEN 提供当前用户的短期令牌。运行 python ai/mcp/check.py 验证两种角色。

[执行与降级](docs/agent-runtime.md) · [业务工具](docs/agent-tools.md) · [评测方法](ai/eval/README.md)

## Docker Compose

使用支持 Linux 容器的 Docker Engine 和 Compose v2。以下命令在 Bash 中生成隔离的临时密钥，重启同一个数据库卷时必须保留原数据库密码。容器版只绑定回环地址。默认配置使用静态服务地址，另有可选 Nacos 覆盖配置。

~~~bash
export MMS_DB_PASSWORD=$(openssl rand -hex 20)
export MMS_KB_PASSWORD=$(openssl rand -hex 20)
export JWT_SECRET=$(openssl rand -hex 32)
export GRAFANA_PASSWORD=$(openssl rand -hex 18)
docker compose config --quiet
docker compose up --build --wait --wait-timeout 240
python3 ops/smoke.py
docker compose down
~~~

- Web 与同源 API 位于 http://127.0.0.1:25173，Prometheus 29090，Grafana 23000，监控账号 admin 使用 GRAFANA_PASSWORD。冒烟测试会创建并审批一张合成申请。
- 可选发现模式使用 docker compose -f compose.yaml -f compose.nacos.yaml up --build --scale material=2 --wait，关闭时使用相同的两个 -f 参数。Nacos 仅加入内部网络。
- MySQL 初始化脚本仅在首次创建空数据卷时执行。已存在数据卷需要按版本迁移。默认和 Nacos 配置已通过 Compose v2.39.4 解析。[查看 GitHub Actions 验收记录](https://github.com/1bkunnn-cyber/inventory-agent-platform/actions/workflows/verify.yml)。[双实例切换与复现实验](docs/deployment.md) 包含各副本的实测命中数。

## 验收与复现

~~~powershell
mvn -B -f material-management-system-app/pom.xml clean verify
npm.cmd --prefix material-management-system-vue ci
npm.cmd --prefix material-management-system-vue run build
npm.cmd --prefix material-management-system-vue test
~~~

浏览器模拟回归使用 Edge 或 BROWSER_PATH。下面是真实本地栈的验收，会新增合成单据、占用测试车辆，并短暂暂停专用 Redis。请先关闭展示实例，避免端口冲突。

~~~powershell
pwsh -File demo/stop.ps1
pwsh -File demo/start.ps1 -Verify -Monitor -MaterialQps 80
. ./demo/env.ps1
python demo/verify.py
$env:CHECK_LIMIT='1'
python demo/submit-check.py
python demo/resilience.py
python demo/dispatch.py
node demo/flow.cjs
python demo/monitor-check.py
pwsh -File demo/stop.ps1
pwsh -File demo/start.ps1 -SkipBuild -Monitor
~~~

JMeter 使用 5.6.3，设置 JMETER_HOME 后在单独的验收实例上运行 python ops/load/run.py。实测使用 -MaterialQps 180。压测与故障演练不要同时运行。详见 [数据与限制说明](docs/portfolio.md)。

</details>

## 维护与安全

数据库由多个服务共享。物资模块已移除对用户、系统应用模块的直接 Maven 依赖。库存一致性采用单库事务；消息采用 Redis List 加数据库回执。服务仍共享 common 实体，兼容列表仍可能全量传输。当前监控未配置外部通知。

迁移旧库前需先备份并检查重复单号及申请来源、负库存、一对一绑定、在途任务归属、明文旧密码和旧文件名。**对外发布前务必检查敏感信息并轮换凭据，替换演示账号和本地监控设置。**
