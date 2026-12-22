# 物资分页与 SQL 对照

## 本机复现

在仓库根目录使用 PowerShell，准备好本机 MySQL 8 的测试账号环境变量 `MMS_DB_USER` 和 `MMS_DB_PASSWORD`。脚本连接 127.0.0.1，只使用 `mms_benchmark`，需要建库、建临时表和索引权限。合成数据使用会话临时表，连接结束自动释放，空库保留。

```powershell
. ./demo/env.ps1
$env:PYTHONIOENCODING = 'utf-8'
python material-management-system-app/mms-material-service/src/test/benchmark.py
```

[脚本](../material-management-system-app/mms-material-service/src/test/benchmark.py) 在同一连接生成 100,000 行，每人 1,000 行，其中 200 行待审。基线包含主键、申请人单列索引与 V2 的状态时间索引。脚本从 [V3](../demo/V3__indexes.sql) 读取本次验证的索引定义，执行前后逐行比较首页的 20 条记录，包括所选全部字段及顺序。V3 用于全新迁移，已经应用过的环境不应重复运行。

## 员工查询待审核申请首页

```sql
SELECT d.id,d.material_id,d.quantity,d.apply_reason,d.create_time
FROM material_applications d
WHERE d.applicant_id=7 AND d.status='待审核'
ORDER BY d.create_time DESC,d.id DESC LIMIT 20 OFFSET 0;
```

本机 MySQL 8.0.44，InnoDB，单连接。每组执行 11 次 EXPLAIN ANALYZE，丢弃第 1 次，记录根节点返回最后一行的毫秒数。两次的结果从 ID 99507 到 90007，按 500 递减，共 20 行。执行计划中索引查找节点的实际输出行数从 1,000 降至 20。

| 条件 | 执行计划摘要 | 中位数（ms） |
|---|---|---:|
| 原索引 | applicant 查 1,000 行，状态过滤剩 200，排序后取 20 | 2.4600 |
| 新增 ix_app_owner_status_time | 按申请人、状态等值定位，逆序读取 20 行，无 Sort | 0.0545 |

原始采样，单位为毫秒。

```text
before 2.35 2.57 2.66 2.57 9.34 3.93 1.23 1.42 1.31 1.54
after  0.0793 0.0616 0.0564 0.0526 0.11 0.176 0.0356 0.0334 0.037 0.0301
```

本实验只隔离申请主表按员工、状态和时间的访问路径。未测量展示名称的关联、COUNT、鉴权、网络、并发负载及其他索引收益。执行计划采样有额外开销，缓存状态和本机负载会影响绝对耗时。V3 也为无状态筛选的员工列表、管理员列表、低库存排序提供候选索引，新增索引会增加写成本与磁盘占用。

## 接口与约束

五组 GET 路径为 `/api/materials`、`/api/material-types`、`/api/material-applications`、`/api/material-inbounds`、`/api/material-outbounds`。追加 `/page` 即可使用分页，响应的 data 含 records、total、page、size。page 从 1 开始，size 默认 20，上限 100。

- keyword 按名称、编号、单号或申请人和理由做包含匹配，转义 %、_ 和 !。前导通配符可能引起扫描。
- 物资及单据可传 status、materialId、warehouseId、typeId、lowStock。申请还可传 urgency。低库存沿用数量不超过 50 的规则。
- 普通员工的单据范围由服务端登录身份确定。列表和总数共用 WHERE 条件，筛选值通过预编译参数传入。排序以 ID 打破时间相同的并列。
- [InventoryLists](../material-management-system-app/mms-material-service/src/main/java/org/mms/repository/InventoryLists.java) 用一次 COUNT 和一次关联投影查询完成分页，避免对每行再取关联对象。旧接口保留全量数组及申请紧急优先，仍有全量传输成本。较深的 OFFSET 仍需跳过前序记录。

## 隔离测试

```powershell
Set-Location material-management-system-app
mvn -pl mms-material-service -am "-Dtest=InventoryTest,InventoryListsTest,MaterialAccessTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

分页交付时 11 项通过，加入创建幂等测试后物资模块共 12 项。H2 分页测试覆盖权限下推后的总数与空页、同时间排序、通配符转义、入出库隔离、低库存阈值及页大小限制。MySQL 查询计划由上面的脚本单独验证。
