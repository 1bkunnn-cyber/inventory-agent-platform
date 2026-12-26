# 盘点复核告警联调

## 长期运行入口

完整故障注入按[故障排查实操](business-demo.md)执行。独立采集可使用相同 Python 依赖，在每个可信租户部署边界内运行以下命令。请替换示例租户号，使用独立的日志目录、回环端口和 Collector。此命令不创建外部服务。

```powershell
python ops/trace_agent.py --log-dir logs/tenant-1001 --tenant 1001 --port 14318 --collector-port 4318
```

* 网关与物料 JVM 加载下节演练使用的 Java Agent，服务名分别为 flow-gateway、flow-material，设置 OTEL_TRACES_EXPORTER=otlp、OTEL_EXPORTER_OTLP_PROTOCOL=http/protobuf、OTEL_EXPORTER_OTLP_ENDPOINT=http://127.0.0.1:14318、OTEL_LOGS_EXPORTER=none、OTEL_METRICS_EXPORTER=none。物料服务控制台格式使用 `trace_id=%X{trace_id} %level %logger %msg%n`，UTF-8 输出至专有目录的 mms-material-service.log。只开放给受信任的本机进程，边缘入口重建追踪上下文，不接受客户端指定的租户或链路标识。
* 参考 ops/trace_collector.py 给专属 Collector 的 Tempo 与 Loki 出口固定设置 X-Scope-OrgID 为 fm-1001，日志附加 job=flowmind。不要把不同业务租户的数据直接汇入同一未鉴权接收端。详见[租户与存储策略](trace-storage.md)。
* 每 100 毫秒读取新增完整行，按租户和请求编号发送批准及回滚日志，关联期 120 秒，内存窗口最多 20000 个跨度。未匹配到白名单业务日志的跨度不会发送。按盘点单维护未恢复集合，同租户其他单据审批通过不清除此故障。独立进程保存文件标识、读取偏移和未恢复编号，重启从检查点继续。每目录仅允许一个进程。轮转时切换当前文件，不保证读取旧文件余尾。异常退出由进程管理器重启。故障窗口可能重发日志，内存跨度不保证重启恢复。
* Prometheus 抓取 127.0.0.1:14318/metrics，作业名 flow-count，静态标签 tenant=相应租户、cluster=环境名。部署 ops/trace-alerts.yml，并把 Prometheus 的 alerting.alertmanagers 指向现有受控 Alertmanager。ops/alertmanager.production.yml 按 team 路由，须为 platform 和 warehouse 分别挂载受管 HTTPS webhook URL 与 Bearer 凭据文件，路径见模板。集群共用路由时接收服务必须按 tenant 和值班授权分发。上线前在预发布验证真实接收端、证书和轮换。

## 首次准备

仅在独立演练环境使用。下列命令在平台根目录执行，下载官方 Windows x64 版本到平台工具目录。Python 运行器还会校验解压后可执行文件的 SHA-256。

```powershell
New-Item -ItemType Directory -Force logs/tools/trace-stack | Out-Null
Push-Location logs/tools/trace-stack
try {
  foreach ($spec in @('prometheus-3.5.0','alertmanager-0.28.1')) {
    $name,$version=$spec.Split('-')
    $file="$spec.windows-amd64.zip"
    $url="https://github.com/prometheus/$name/releases/download/v$version"
    curl.exe -fsSL "$url/$file" -o $file
    if ($LASTEXITCODE) { throw '下载失败' }
    $hash=(Get-FileHash $file).Hash
    $ref=curl.exe -fsSL "$url/sha256sums.txt" | Select-String -SimpleMatch $file
    if (!$ref -or $ref.Line -notmatch $hash) { throw '官方摘要不一致' }
    tar.exe -xf $file --strip-components 1 "$spec.windows-amd64/$name.exe"
    if ($LASTEXITCODE) { throw '解压失败' }
  }
} finally { Pop-Location }
```

## 演练信号与联动检查

`ops/trace_alert.py` 使用独立端口、独立数据目录和空集群地址，由真实 Prometheus 抓取 `flow-count` 作业。Prometheus 通过 Alertmanager 发送通知到本机一次性 webhook。每秒抓取、每秒计算，分组等待为零，恢复通知打开。演练不会向组织值班人员发消息。

* 复核失败信号持续为 1 时，`FlowCountReviewFailed` 匹配，控制台应打印 `ALERT_PASS firing`。
* 排查时按事件所属租户进入 Grafana，查看 rollback 日志与 SQL 子跨度，再核实事务回滚和调整流水。成功后信号恢复为 0，应出现 `ALERT_PASS resolved`，测试校验两次告警指纹相同。指纹标识同一告警，和每次请求独有的 Trace ID 用途不同。
* 采集目标消失、持续不可达或指标缺失一分钟会匹配 `FlowCountSignalMissing`。抓取中断也可能导致原表达式不再匹配，因此值班人员收到恢复通知时仍须验证采集目标健康、最新业务结果和流水。
* 指标只表示当前异常状态。短于抓取周期的失败可能被漏掉。回环 webhook 与本机临时 TSDB 在演练结束后销毁。

## 生产部署边界

发布时将 `ops/trace-alerts.yml` 放入已受控的 Prometheus 规则目录，检查现有规则名是否冲突。使用 `promtool check rules` 检查后再加载，并确保作业名为 `flow-count`。为仓储值班配置 team=warehouse 路由，为采集异常配置 team=platform 路由，接收端打开 send_resolved。按实际故障预算调整分组等待、重复间隔及抓取周期。正式环境需要持久状态、分租户事件生命周期、对接 TLS 认证的通知端、接收端去重、告警接收审计及无人响应升级机制。不得将一次性 webhook 地址、合成数据或进程内临时状态照搬到生产，也不要给指标附加订单号、令牌或 Trace ID 标签。

当前演练只验证本机通知路径，未接入外部值班系统，也未验证生产高可用、跨主机投递或通知供应商故障。
