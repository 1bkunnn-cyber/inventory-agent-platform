# FlowMind V21 验收与接管

## ADR 022　先验证能恢复，再决定是否切流

本轮交付边界为单机试用。按[部署预检](deploy-v21.md)隔离演示卷和试用卷，按[源码交付](release-v21.md)核对来源、归档清单和逐文件摘要。CI 在前后端通过后对解压目录执行容器验收，再上传源码包。人工审批、生产密钥注入和流量切换留给目标环境。保留前一份已验包和对应库快照，禁止把新版写入过的数据卷直接挂给不兼容的旧版。

### MySQL 8 值班操作

使用 Python 3.10+ 和 cryptography>=44,<49。在受控主机安装匹配版本的 MySQL 客户端，MYSQL_BIN 指向客户端目录。下例端口、账号和库名仅为示例，工具只连回环。通过秘密管理器分别注入 MMS_DB_PASSWORD 与 FLOW_BACKUP_KEY，后者为随机 32 字节的 64 位十六进制编码，按密钥版本异地保管。不要把密钥放入归档目录。限制本机进程、临时目录与备份目录访问，临时盘须加密并能容纳完整明文 SQL。仅恢复来自可信备份主机的归档。

1. 隔离写入口，停任务、服务和迁移，确认无写事务。脚本对表计数的两次比对发现不了等行数更新。确认备份账号可见所有对象、视图和存储对象，只有 InnoDB 数据表，未定制触发器、事件或存储程序。目标预置视图定义者及授权。确认备份盘支持硬链接。
2. 在源端执行下列命令，每条检查退出码。失败立即停止，备份采用唯一新文件名。记录输出 UTC、密钥版本和包摘要，复制到独立故障域后再验一次。

```powershell
python ops/recovery.py check --port 3307 --schema portfolio --user backup
python ops/recovery.py backup --port 3307 --schema portfolio --user backup --file snapshot-001.fmb
python ops/recovery.py verify --file snapshot-001.fmb
```

3. 使用不同实例 UUID 的空目标，切换目标凭据。恢复账号须能建库、建表、导入和重建视图。仅在整包认证通过后才创建同名库。中途失败隔离该实例，调查后换干净目标重试。保留原库，禁止覆盖重试。

```powershell
python ops/recovery.py restore --port 3308 --schema portfolio --user restore --file snapshot-001.fmb
python ops/recovery.py check --port 3308 --schema portfolio --user restore
```

4. 复核表计数、视图、事件、权限、库存与预占。脚本不能证明所有字段逐字相同。轮换 JWT 和数据库凭据，重新登录，核对成员权限与未完成单据，检查任务租约及外部副作用后再启用消费者。对比快照后业务流水，人工补录前先核对幂等键。确认唯一写主库再切流。切流后发生写入须先核对增量再决定回切。

该方案只覆盖 MySQL 逻辑快照。附件、向量库、Redis、外部工具、数据库账号及密钥需另外备份。没有 binlog 回放，故障时可能丢失从最近可恢复快照到故障时的全部新写入。演练故意在快照后提交一个标记，恢复后验证其缺失。禁止用本机秒数承诺生产 RTO 或 RPO。

## 面试复验

在具备本地依赖缓存的 Windows 主机用 JDK 21、Maven、MySQL 8 和仓库既有的 Qwen3-1.7B 运行。监控联调另设 PROMETHEUS_HOME 与 GRAFANA_HOME 指向本机工具目录，并启用 FLOW_MONITOR_CHECK=1。脚本会创建临时实例。按顺序运行，任一失败停止。

```powershell
mvn -o -q -f material-management-system-app/pom.xml verify
$env:FLOW_PROBE_CURRENT_ONLY='1'
$env:FLOW_HTTP_CHECK='1'
$env:FLOW_AGENT_CHECK='1'
$env:FLOW_QWEN_CHECK='1'
$env:FLOW_DR_CHECK='1'
python ops/mysql_probe.py
```

按[业务评测](agent-value.md)检查每题原始选择、草稿、模式和落单。多意图保护是中文关键词规则，可能漏掉同义表达或拦下含在途的明确申请。即时缺口不扣未到货量，净采购分析另看 Team 证据。任何模型结果仍须人工核实。

## 2026-12-23 本机工作树实测

- MySQL 8.0.44，51 表、2 视图、20,006 单，归档 4,200,471 字节。备份 1.50 秒，导入含核查 2.06 秒，从初始化第二实例至业务复验 22.91 秒。拒绝错误密钥、篡改、原实例、已有库和人为账差。初始 40，申请 8，发出 3。恢复后重放仍只一笔 -3，取消余量后实存 37、预占 0。快照后 1 个标记丢失符合预期。
- HTTP 各 20 次，整表、首页、深页 P95 分别为 211.48、51.00、58.42 毫秒。6 个监控面板有数据，加载 13 条规则。Java 报告合计 108 项无失败或跳过，运维测试 24 项通过。独立 Compose 渲染两套配置各 13 服务，未启动 Docker，未跑远端 CI。
- 按评测文档题号，离线规则六题全选工单，仅第 1、4 题正确，耗时 15 至 32 毫秒。Qwen3-1.7B Q4_K_M 双线程单槽依次选工单、领用、采购、工单、领用、采购，6 题均正确，766 至 1375 毫秒。早期三题探测曾将采购判为领用，仅 2/3，不能据此假定稳定正确。所有路由草稿均撤销。此处没有客户收益或生产准确率数据。
- 同一需求 20，Support 显示可用 11、即时缺口 9，无草稿，强制确认被拒。Team 另核已发 5、预占 4、在途 3，算出净需求 6，无制度证据转人工复核。计算由业务逻辑完成，模型只评测路由。
