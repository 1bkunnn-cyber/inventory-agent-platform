# FlowMind V20 单据查询、异步恢复与监控

## 面试复现

日常试用沿用 [V19 的准入流程](flow-v19.md)。演示账号与试用库继续隔离。下列验收使用临时合成数据，不要求模型服务。Windows 环境准备 JDK 21、Maven、Node、Edge、Python 3.10+ 和 MySQL 8.0.44 的 bin 目录。首次构建需要下载依赖。完整探针还需本机 Prometheus 3.5 和 Grafana 12.3 的程序目录。请在新解压目录执行。

```powershell
mvn -f material-management-system-app/pom.xml verify
$env:MYSQL_BIN='C:\Program Files\MySQL\MySQL Server 8.0\bin'
$env:FLOW_PROBE_CURRENT_ONLY='1'
$env:FLOW_HTTP_CHECK='1'
$env:FLOW_MONITOR_CHECK='1'
$env:PROMETHEUS_HOME='D:\tools\prometheus-3.5.0.windows-amd64'
$env:GRAFANA_HOME='D:\tools\grafana-12.3.0'
python ops/mysql_probe.py
Push-Location ops
& "$env:PROMETHEUS_HOME/promtool.exe" check rules rules.yml
& "$env:PROMETHEUS_HOME/promtool.exe" test rules rules.test.yml
Pop-Location
Set-Location material-management-system-vue
npm ci
npm run build
npm test
```

请将工具路径改为本机安装位置。未安装监控程序时，将 FLOW_MONITOR_CHECK 设为 0 并跳过 promtool。CURRENT_ONLY 模式无需 Git 历史，仍会比较全量与分页 HTTP 请求。完整 Git 工作树可取消该选项，额外执行 10dc979 对账基线。临时服务只监听回环地址，脚本退出后清理本次实例。MySQL 探针会离线执行 Maven，须先成功构建。前端测试使用拦截响应，另有真实 Spring HTTP 验证。

## 单据与权限

工作台使用 `GET /api/flow/{t}/documents/page?queue=all&limit=20`。items 按 ID 倒序，下一页传 before=nextBefore，空值表示末页。limit 允许 1 至 100。queue 可取 all、mine、review、work、done。q 支持标题、备注、部门、状态、类型及编号，百分号与下划线按普通字符处理。

服务在同一个可重复读事务中读取成员关系、队列计数和页面。精确计数覆盖本次关键词命中的全部可见单据，不受翻页游标影响。翻页之间有新写入时计数可变化。游标不提供跨请求冻结快照。前端切换租户、搜索或切换队列时取消上次请求并忽略迟到结果。失败时重试当前页，不回退到全量加载。

### 本机 HTTP 对照

临时 MySQL 8.0.44 与物资服务，JVM 堆上限 384 MB、2 个逻辑处理器。插入两个部门共 20,000 张合成工单，另有验收使用的 1 张工单。以管理员身份在同一实例交替请求保留的全量接口、首页和约第 15,000 条后的游标页。每种请求预热 3 次，测 20 次。时间从发出 HTTP 请求到读完响应，不含客户端 JSON 解析。字节数为未压缩响应正文。

| 查询 | P50 毫秒 | P95 毫秒 | 正文字节 |
| --- | ---: | ---: | ---: |
| 全量 20,001 条 | 186.63 | 248.46 | 7,660,084 |
| 首页 20 条 | 45.70 | 66.30 | 7,770 |
| 深页 20 条 | 56.07 | 67.26 | 7,749 |

校验全量前 40 个 ID 与两页拼接一致，普通成员只能看到所属部门及权限范围内的 10,001 张。该测试只比较获取工作台首屏所需的代价，不代表完整遍历耗时、混合业务并发容量或生产 SLA。精确计数仍要扫描可见集合，子串搜索未使用全文索引。AI 兼容路径仍可调用全量接口。大租户上线前需按真实数据分布验证计数与搜索的成本。

## ADR 020　故障恢复的提交边界

- 事件投递每笔独立事务，以 SKIP LOCKED 领取到期事件，不先缓存一批 ID。每轮最多 50 笔，超过 2 秒后停止领取下一笔，单笔事务超时为 10 秒。用保存点回滚失败的收件写入，同时保留事件行锁并登记退避。连接中断或事务整体失效时由下一轮重新领取。
- 同一事件和用户只保留一条站内收件。缺失审计或租户、单据引用不一致会触发失败流程。第 5 次失败进入 FAILED。管理员先修复原因，再调用 `POST /api/flow/{t}/events/{id}/retry`。事件列表优先展示失败项，最多 500 条。
- Studio 以实例标识和租约版本保护写入。Team 在执行超时终止前再次锁定并验证当前租约。提交结果未知时不再把提交异常当作业务失败进行第二次写入。租约保护数据库提交，不能保证外部工具的副作用只执行一次。
- 在独立 MySQL 库锁住前 50 行，让第 51 行在写收件箱之后、标记 SENT 之前违反约束。第 52 行仍可投递。测试推进 nextAt 触发 4 次退避和 1 次终止，解除约束后模拟已有一条收件并由两个执行器补投。最终 52 条成功、104 条唯一收件。缺失审计的额外事件被拒绝。
- Studio 测试在单独的 JVM 提交检查点，再在执行 DONE 后、事务提交前退出。验证未提交写入回滚、租约有效时不能抢占，随后在测试库推进到期时间，新执行者以第 2 代租约从检查点 2 恢复。Team 另测过期执行者无法终止新任务。以上没有测量自然等待 45 秒的端到端恢复时长。

## 监控和排障

Grafana 面板 UID 为 flow-recovery。六张图覆盖分页平均耗时、投递结果、过期写入、执行器异常、失败积压和超期积压。采样失效时先恢复采样，不能将无数据视为零。指标不含租户、用户或任务 ID。

| 告警 | 判定和处置 |
| --- | --- |
| FlowWorkerErrors | 同队列和阶段 5 分钟内错误增量达到 3，检查调度线程、连接池和续租日志 |
| FlowLeaseContention | 同队列 5 分钟内拒绝过期写入增量达到 5，核对任务执行时间、数据库时间和接管记录 |
| FlowDeliveryTransactionErrors | 5 分钟内轮询事务错误增量达到 3，核对连接、锁超时和死锁记录 |
| FlowDeliveryFailed / Overdue | 检查失败列表及积压，修复数据或投递条件后再重试 |

本机以临时 Prometheus 抓取真实物资服务，经 Grafana 数据源代理执行六条面板查询，验证均返回有限数值，并检查 13 条告警规则运行健康。规则文件另经 promtool 检查和用例测试。未覆盖告警通知送达、其他三个服务的监控或远端 CI。

## 升级和回退

V19 存量库先备份并在副本确认索引空间和建索引时间。暂停写入，执行 `demo/V20__paging.sql`，再部署服务与前端。SQL 新增三条单据索引和一条事件索引，已有卷不重跑容器初始化。原始 SQL 只执行一次，中断后先核对 SHOW INDEX 并补齐缺项。新健康检查要求事件索引存在。空库由 Compose 按顺序初始化。

需要回退时先恢复 V19 前端、服务与 Compose 健康检查，再在维护窗口执行 `demo/U20__paging.sql`。仅删除本轮索引，不删除业务行。MySQL 探针验证过撤销和重新应用。未对生产规格大表执行在线 DDL 或备份恢复演练。
