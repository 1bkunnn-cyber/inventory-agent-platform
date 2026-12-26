# FlowMind 领用与采购演示

## Grafana 故障排查实操

Windows x64 先按下节准备 Java Agent、Python 包及环境变量，构建服务。前端目录执行 npm ci，本机需有 Edge。回到仓库根目录，首次准备以下独立工具。解压前请核对官方发行摘要。

```powershell
$ErrorActionPreference='Stop'
New-Item -ItemType Directory -Force logs/tools/trace-stack | Out-Null
Push-Location logs/tools/trace-stack
try {
  curl.exe -fsSL https://github.com/grafana/tempo/releases/download/v2.9.0/tempo_2.9.0_windows_amd64.tar.gz -o tempo.tar.gz
  tar.exe -xf tempo.tar.gz tempo.exe
  curl.exe -fsSL https://github.com/grafana/loki/releases/download/v3.7.11/loki-windows-amd64.exe.zip -o loki.zip
  Expand-Archive loki.zip -DestinationPath .
  curl.exe -fsSL https://github.com/open-telemetry/opentelemetry-collector-releases/releases/download/v0.137.0/otelcol-contrib_0.137.0_windows_amd64.tar.gz -o collector.tar.gz
  tar.exe -xf collector.tar.gz otelcol-contrib.exe
  curl.exe -fsSL https://dl.grafana.com/oss/release/grafana-12.3.0.windows-amd64.zip -o grafana.zip
  if ((Get-FileHash grafana.zip).Hash -ne '79EA9C13C45AF8F0AB91D214C1DEB26DC5361885AB14DFC6FBC469438537078C') { throw 'Grafana 包摘要不符' }
  tar.exe -xf grafana.zip
} finally { Pop-Location }
```

每次演示保留下节的追踪和盘点变量，在同一终端运行以下命令。自动验收可把停留时间设为 0。

```powershell
$env:GRAFANA_HOME=(Resolve-Path logs/tools/trace-stack/grafana-12.3.0).Path
$env:FLOW_TEMPO_CHECK='1'
$env:FLOW_DEMO_SECONDS='600'
python -u ops/mysql_probe.py
```

1. 先按[告警准备](trace-alerts.md)安装 Prometheus 与 Alertmanager，再运行上方演练。浏览器自动使用临时 Viewer 身份登录，禁止匿名访问。打开 logs/trace-review.html，切换到故障回滚，沿网关、物料服务找到红色 UPDATE flow_stock_count。下方 Loki 只展示同一 Trace ID 的复核日志。对比 COUNT_PASS，确认注入失败后库存没有改变。
2. 返回复核记录，打开 approved 行。对比 INSERT flow_adjustment、UPDATE flow_resource 和最后的审核写入。流水唯一性由 MySQL 演练验证。日志耗时来自控制器，链路覆盖网关，两者范围不同。
3. 验收应同时出现两条 STORAGE_PASS 和两条 BROWSER_PASS。截图在 logs/trace-index.png、trace-rollback.png、trace-approved.png。最近 30 分钟内可用 python ops/trace_demo.py 重放保留原时间戳的本地证据，超时请重新采集。

实时演练按日志 MDC 中的 trace_id 关联盘点批准及数据库异常。日志时间为采集时间。第一次 LIVE_PASS 必须出现在重试前，第二次必须出现在盘点演练结束前。另行启动 trace_demo.py 仅用于回放。演练结束删除临时存储，本地截图和证据文件需独立管理。参见[留存与租户边界](trace-storage.md)。

## 用 OpenTelemetry 定位盘点复核失败

在 Windows 仓库根目录完成下方 Maven 构建后，使用临时 MySQL 和合成数据运行。需要本地 MySQL 8 客户端与服务端。首次准备依赖后可离线重跑。

```powershell
New-Item -ItemType Directory -Force logs/tools/otel | Out-Null
curl.exe -fsSL https://repo.maven.apache.org/maven2/io/opentelemetry/javaagent/opentelemetry-javaagent/2.20.1/opentelemetry-javaagent-2.20.1.jar -o logs/tools/otel/agent.jar
python -m pip install --target logs/tools/otel/py opentelemetry-proto==1.38.0 protobuf==6.33.6
$env:PYTHONPATH=(Resolve-Path logs/tools/otel/py).Path
$env:FLOW_TRIAL_ONLY='1'
$env:FLOW_HTTP_CHECK='1'
$env:FLOW_COUNT_CHECK='1'
$env:FLOW_TRACE_CHECK='1'
$env:FLOW_SKIP_PAGE='1'
python ops/mysql_probe.py
if ($LASTEXITCODE) { throw '本轮追踪失败，请勿使用上次报告' }
Get-Content logs/trace-count.json
```

Java Agent 通过摘要检查后只加载到临时网关和物料进程。OTLP 接收端仅绑定本机，原始报文可能包含 SQL 和异常信息，只在内存解析。输出仅保留允许的服务与操作名、追踪和父子编号、状态、耗时。使用独立终端，演练结束后关闭以清除环境变量。

先看 COUNT_PASS 验证余额、调账流水和事务回滚，再看两行 TRACE_PASS。JSON 每条链从网关接收、网关转发、物料服务到 JDBC。检查同一 trace 下相邻 parent 与 id 是否相符。status 2 表示错误，0 表示未设置。各层耗时嵌套，不能相加。数据库耗时包含驱动与网络，不能据此断言发生锁等待。仅模拟本地单实例路由，未采集真实生产流量。追踪开关默认关闭。

## 面试复验 · 盘亏两件和领用三件如何分账

在下方断网演练命令中，运行 mysql_probe.py 前设置 `$env:FLOW_COUNT_CHECK='1'`。要同时演练空表降级和有历史时的降级保护，将 FLOW_TRIAL_ONLY 换为 FLOW_PROBE_CURRENT_ONLY。演练只操作临时实例，故障触发器不进入业务迁移。

1. 在实物盘点页，由主管或管理员选择库存物资，先开始盘点再清点。待录数接口隐藏账面，已有资源列表权限仍然有效。填写实盘数和说明后由另一位管理员复核。只有一位管理员的团队可以由主管录数。
2. 初始 40，预占 8。录入 38 后先发 3，旧盘点复核应变为 STALE。重新清点 35，账面 37，差异为 −2。若录入 4，低于预占 5，批准返回 409，应驳回并核实待发单据。
3. 在批准的最后一步注入数据库错误，验证库存仍为 37、待复核且无调整。解除故障后用同一管理员并发提交两次批准。核对 COUNT_PASS，实存 35、冻结 5、可用 30。发放流水 −3，调整流水 −2，领用单仍只发了 3。恢复后再次批准，核对 COUNT_RESTORE_PASS。

### 设计与升级限制

盘点单保存开始时的库存、预占、最近收发和调整流水编号。复核锁定盘点单与库存行，再读取最新流水。业务写入在同一事务内完成，调整表按盘点单唯一。账面应等于期初加收发流水再加调整流水。两次快照之间完全抵消的临时预占不留收发流水，系统只比较当前冻结量。盘点不会冻结仓库作业。

已有库先停写、备份，再应用 demo/V22__count.sql。空表可用 demo/U22__count.sql 降级，必须用遇错即停的同一 MySQL 会话。有盘点历史时禁止直接降级，旧版本的账面公式不含调整项。恢复旧快照后先完成迁移再接入新版。历史列表最近 100 条，台账仅展示最近 50 条调整。尚无整仓扫码、跨库位盘点和实物交接凭证。

## 面试复验 · 扣库成功后断网，仓管员还要再发一次吗

先让观察者预测三个结果。查询会不会发货，换一个账号能不能查到同一个请求，重放时把数量改大能不能再次扣库。

Windows 本地需 JDK 21、Maven 依赖缓存、MySQL 8 完整客户端和服务端、Python cryptography。以下命令使用临时实例和合成用户，各步失败即停止。

```powershell
mvn -o -q -f material-management-system-app/pom.xml verify
if ($LASTEXITCODE) { throw '构建失败' }
$env:FLOW_TRIAL_ONLY='1'
$env:FLOW_HTTP_CHECK='1'
$env:FLOW_DR_CHECK='1'
$env:FLOW_SKIP_PAGE='1'
python ops/mysql_probe.py
```

1. 初始 40，申请 8，审批后发放 3。一次性代理等真实服务返回 200 后关闭下游连接。检查 LOST_RESPONSE_PASS。只读回执按租户、操作者、请求号查询并复核当前可见范围、目标和原始参数。另一账号返回 UNKNOWN，改成 4 件查询或重放均返回 409。
2. 同一命令先在源库重放，再从加密快照恢复到第二实例重放。看 DR_PASS，取消余量后库存 37、预占 0，只有一笔 -3 流水。若快照早于原命令，记录可能丢失，须核对实际交接后再决定如何补录。
3. 在前端目录运行 npm test。浏览器测试用模拟接口，桌面端刷新后点击“只查回执”，断言未发第二次写请求。手机端收到 UNKNOWN 后保留原请求供重试。待确认请求存在当前标签页的 sessionStorage，关页后无法靠它找回。

回执只证明数据库曾提交，不能证明实物已交接。UNKNOWN 也可能表示事务还在执行，不应换请求号重提或重复交货。

本地演示服务启动后，在仓库根目录执行 `python ops/delivery_smoke.py`。脚本只需 Python 3 标准库，使用演示账号 manager 和 staff（用户 ID 2），密码均为 Demo2026!。

默认 API 为 http://127.0.0.1:25173/api。可以加 `--base http://127.0.0.1:19999/api` 指定本机网关。每次运行创建并保留独立租户。成功时输出一行 JSON，status 为 PASS，tenant 为租户名称。

## 查看验收结果

1. 在[本机工作台](http://127.0.0.1:25173/login)登录 manager，进入协同中心（/flow），选择输出中的 delivery- 开头的租户。
2. 在“业务单据”找到“培训领用耳机”和“补购培训耳机”。打开“处理与记录”，每单应各有一次创建、批准、完成。
3. 在“资源台账”找到“培训耳机”，点击“库存对账”。期初 10，领用 −3，采购 +5，账面与实存均为 12，预留为 0。按单据编号核对两笔流水。
4. 脚本还验证员工自审返回 403、同一请求编号更改数量返回 409、重复提交返回同一单号、重复完成未增加流水和审计记录。

## 手动再领用一件

在隐私窗口登录 staff，选择同一租户。在“业务单据 → 发起业务”填写标题，选择领用、培训耳机，数量填 1，点击“提交审批”。在 manager 窗口刷新并确认租户，查看“资源台账”，总量应为 12，预留为 1。打开新单的“处理与记录”，点击“批准”，此时余额不变。再在“本次发放”填 1，点击“确认发放”并确认，回到台账核对总量 11、预留 0，新增一笔 −1 流水。
