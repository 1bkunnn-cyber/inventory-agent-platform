# FlowMind 服务排障

使用 ops/prometheus.yml 或 ops/prometheus-local.yml。在 Prometheus Targets 确认 material 端口 18083 的 /actuator/prometheus 每 5 秒抓取成功，再到 Alerts 查看 flowmind 组。规则每 10 秒计算，外部通知需要接入 Alertmanager。

| 告警 | 条件与处置 |
|---|---|
| TeamSampleStale | 单实例上次成功采样距今超过 60 秒并持续 30 秒。检查时钟、调度线程、数据库连接池与 fm_team 查询错误。每 15 秒采样一次，失败保留旧值，确认时间戳恢复更新。 |
| TeamDeadlineOverdue | 活跃团队最长逾期超过 60 秒并持续 30 秒。共享数据库取新鲜样本最大值。按下方 SQL 核对积压，检查 Team scheduler failed、Team lease renewal failed 日志和数据库锁等待。恢复消费者后确认逾期归零。 |
| TeamAdmissionPressure | 5 分钟估算拒绝至少 5 次。对照各租户 RUNNING 数与 studio.team.queue-limit（默认 64），对重复提交退避，先确认消费速度再调整容量。 |
| McpRequestFailures | 同服务同操作 5 分钟估算失败至少 3 次。timeout 检查网络和 3 秒总期限，error 检查认证、握手与只读声明，tool_error 检查工具业务返回。重试 discover 和授权的只读 call，确认 success 增长。 |

```sql
SELECT tenant_id, COUNT(*) AS running, MIN(deadline) AS earliest
FROM fm_team WHERE status='RUNNING' GROUP BY tenant_id ORDER BY earliest;
```

按服务查看最近 5 分钟平均耗时（秒），包括握手、发现和响应读取。

```promql
sum by (service, operation) (rate(flowmind_mcp_request_seconds_sum[5m]))
/
sum by (service, operation) (rate(flowmind_mcp_request_seconds_count[5m]))
```

MCP 只统计通过客户端路由校验的请求。按配置服务名、操作和结果分组，不记录查询、令牌、租户或地址。首次请求才创建对应序列，首次抓取前的增量可能漏计。无流量时平均耗时无定义。

在仓库根目录执行以下检查，Java 单测运行 material 模块的 TeamQueueTest 和 McpClientTest。

```sh
promtool check rules ops/rules.yml
promtool test rules ops/rules.test.yml
```
