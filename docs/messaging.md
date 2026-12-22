# 部门缓存与库存告警

## 启用

在隔离的 MySQL 8 演示库中，先应用 V2，再应用 [V4__events.sql](../demo/V4__events.sql)。V4 可以重复执行，不会重置消费记录。用户服务与系统服务连接同一个独立 Redis 实例。示例环境变量如下。

```powershell
$env:SPRING_DATA_REDIS_HOST = '127.0.0.1'
$env:SPRING_DATA_REDIS_PORT = '16379'
$env:SPRING_DATA_REDIS_DATABASE = '0'
$env:MMS_EVENTS_ENABLED = 'true'
```

用独立实例或逻辑库隔离不同环境。命令行参数优先于环境变量，启动脚本中显式指定的端口和库号应与检查命令一致。Redis 需要支持 List 与 Lua，本地 Redis 3.0.504 可使用这组指令。应用仅支持本方案的单实例键布局。开关默认关闭，只控制系统服务的投递和消费任务。查询告警仍需 V4 表。

## 部门缓存

已登录用户读取 `GET /api/departments` 或 `GET /api/departments/{id}` 时，服务先验证身份，再读取共享的部门快照。只缓存 ID、名称、描述和创建时间。账号、密码、令牌和权限判断均不进缓存。最多保存一份 200 行以内的 DTO 数组，超过时直接返回数据库结果。按 ID 查询也从这份列表筛选，适用于小型部门目录。

- `mms:departments:v1:data` 保存 60 秒。未命中时建立最长 5 分钟的随机代次键 `mms:departments:v1:generation`。回填 Lua 脚本在同一操作内核对代次并写入。
- 新建、修改和删除在 Spring Data 仓库事务提交后同时删除两个键。旧代次的并发读无法再次填入已经失效的数据。
- Redis 超时或解析失败时读取数据库，写入失败仍返回已查询结果。失效失败不撤销已提交的写入。Redis 恢复后可能短时读到旧值，正常情况下由 60 秒 TTL 清理。缓存仅提供最终一致性，不用于鉴权或库存决策。

## 异步链路

库存事务提交的 `stock_movement` 是持久事件来源。系统服务默认每 2 秒扫描缺少回执的流水，按主键去重登记到 `stock_delivery`，每轮最多 64 条。使用反连接可发现晚提交的小 ID。数据规模增长后需评估扫描成本，可改为库存事务内同步登记待投递行。

1. 投递方通过带到期条件的 UPDATE 领取回执，增加尝试次数，设置下一次可投递时间。首次超时 10 秒，随后按 20、40、80、120 秒退避，封顶 120 秒。重试不设次数上限。
2. 消息只含流水 ID。Lua 原子检查就绪队列上限 2048，清理同 ID 的处理中副本，再 LPUSH 至 `mms:stock:v1:ready`。发布失败、实例重启或 Redis 数据丢失后，未完成的数据库回执仍可重投。
3. 消费方默认每秒用 RPOPLPUSH 将消息转入 `mms:stock:v1:processing`，每轮最多处理 64 条新消息，并尝试恢复一条未确认消息。在同一数据库事务中，只有首次将 consumed_at 从 NULL 更新成功的消费者才会检查余额并写入告警。失败时事务回滚。提交成功后 LREM 确认，确认丢失时允许重复消费。数据库回执和告警主键保证每条流水最多一条告警。
4. 管理员调用 `GET /api/warehouses/alerts`，按告警时间和流水 ID 倒序读取最近 100 条。返回字段为 movementId、materialId、name、quantity、threshold、createdAt。**quantity 是异步消费时读取的物资余额快照**，阈值为 50，余额小于或等于阈值才生成告警。已恢复库存不会删除历史告警。多条流水可对应同一余额，消费前已补货可能没有告警。接口不表示当前缺货清单，也不还原每笔变动后的余额。

投递语义为至少一次，消费端对同一流水幂等。Redis 并非持久事实来源。两项任务在系统服务内部独立调度，间隔由 `mms.events.publish-ms` 和 `mms.events.consume-ms` 配置。故障期间处理中的消息也可能先于数据库重投周期被再次消费。长期失败需人工检查日志、表结构和 Redis 可用性，不应直接删除回执。

## 验证与监控

在应用根目录运行 `mvn -o -pl mms-user-service,mms-system-service -am test`。缓存和消息单测使用模拟依赖，不连接演示库。真实链路验证应在独立演示环境执行。

- 登录后连续读取部门两次，观察 user 的 `mms.cache.requests`，result 标签为 miss、hit 或 fallback。修改部门后重新读取，核对最新值。失效异常计入 `mms.cache.invalidation.errors`。
- 提交一笔使库存降至 50 或以下的出库，等待消费。观察 system 的 `mms.events`，result 标签为 published、retry、consumed、duplicate 或 error。Prometheus 将点号替换为下划线，计数器以 _total 结尾。标签首次出现时创建对应计数器。
- 仅在可丢弃测试环境中模拟 Redis 故障，核对部门仍可读取，恢复后观察未消费回执自动完成。检查下面的结果，反复投递同一流水也只能看到至多一条告警。

```sql
SELECT s.id, d.attempts, d.next_attempt_at, d.consumed_at, a.quantity, a.created_at
FROM stock_movement s
LEFT JOIN stock_delivery d ON d.movement_id=s.id
LEFT JOIN stock_alert a ON a.movement_id=s.id
ORDER BY s.id DESC LIMIT 20;
```
