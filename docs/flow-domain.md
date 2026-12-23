# FlowMind 业务域

按[分批履约说明](flow-v18.md)初始化 MySQL 8。仅演示库在 V7 之后、V11 之前执行 demo/flow_seed.sql。重复执行保留已有业务数据。示范中心的 manager 和 staff 分别为 ADMIN、MEMBER。Flow 资源独立记账，与旧 materials 库存互不影响。

工作台默认请求 [V20 分页接口](flow-v20.md)。旧版 documents 全量读取保留给兼容调用。

## 访问范围

所有 HTTP 请求都用 Bearer 登录令牌。CurrentUser 提供操作者 ID。后台任务调用 FlowService 时也必须传入已认证操作者 ID。服务重新查询租户成员关系，旧系统的 MANAGER 身份不自动赋予租户权限。

- GET /api/flow/tenants 查询自己的租户。POST 提交 name 创建租户，创建者为总部 ADMIN。
- 以下路径均相对于 /api/flow/{tenantId}/。GET members 返回组织内成员。ADMIN 可查看全部组织，POST members 用 userId、role、org 添加或调整其他账号。移除和权限变更审计见 [V19 团队准入与撤权](flow-v19.md)。
- GET resources 查询租户共享资源。ADMIN 与 MANAGER 可 POST name、kind、total。ROOM 为独占资源，STOCK 初始数量允许为零。
- GET documents 与 GET documents/{id}/audit 使用相同范围。ADMIN 可看全部，MANAGER 可看同组织，MEMBER 可看同组织内自己发起或获派的单据。组织以提交时为准，成员调岗后按新范围读写。
- GET events 和 POST events/{id}/retry 限 ADMIN。GET inbox 查询本人最近 100 条可见通知。

## 单据与履约

POST documents 传 requestId、type、title，可传 note。提交后为 PENDING，version 从 1 开始。POST documents/{id}/actions 传新的 requestId、当前 version、action，可传 note。管理员和本组织主管可以 APPROVE、REJECT、ASSIGN、COMPLETE，禁止通过或驳回本人申请，即使申请人为 ADMIN。申请人及管理者可 CANCEL 未终结单据。终态为 REJECTED、CANCELLED 或 COMPLETED。

| type | 附加字段 | 行为 |
| --- | --- | --- |
| STOCK | resourceId、quantity | 提交预占，驳回或取消释放，批准后完成时同步扣除实存与预占 |
| PURCHASE | resourceId、quantity | 批准后 COMPLETE 表示一次性全部验收入库 |
| BOOKING | resourceId、startAt、endAt | 数据库本地时间，如 2099-03-08T10:00。按左闭右开区间检查待审和已批准预约，终结后释放 |
| TICKET | slaHours 默认 24，可选 1 至 8760 | 从提交计时，未终结且超过 dueAt 时 overdue 为真。批准后通过 ASSIGN 和 assigneeId 派给同组织成员，可改派。获派人也可完成 |

## 到期处理

库存提交时冻结 24 小时，待审或批准后未领用的库存到期自动释放。待审预约在预约开始时失效，批准后解除审批期限。到期后系统拒绝继续审批或核销已失效的预占。扫描器每 30 秒最多检查 100 张到期单据，按单据加锁并跳过其他实例已锁定的记录。过期单据进入 CANCELLED，审计动作为 EXPIRE。仍在处理的超时工单保留原状态，通过 SLA_OVERDUE 事件提醒一次。系统审计使用 actorId 0，单据版本递增，客户端遇到版本冲突需刷新。

## 事务和重试

独立单据命令以 READ COMMITTED 隔离运行。先共享锁定成员关系，再通过 flow_command 的租户、操作者、请求键主键锁定本次命令。新建时锁定所用资源行，预约再检查重叠单据。状态变更先锁单据行，再更新关联库存或检查获派人。相同请求串行重放，互不相关的资源可并行。可用库存使用条件更新，单据更新比较版本。单据、库存、审计、待投递事件在同一事务提交。租户、操作者、requestId 共同标识一次命令。原请求重放返回当前可见单据，复用键改变内容或提交旧版本返回 409。独立单据事务遇到死锁等悲观锁失败时先回滚，再随机等待并重试，最多执行三次。Studio 外层事务内的调用沿用原事务，由外层调用者负责整体重试。H2 不支持 FOR SHARE，成员共享锁需通过 MySQL 验证。

投递任务每 3 秒扫描至多 50 条事件，跳过已锁行。按投递时的权限写入站内收件箱，以事件和接收人去重，成功后事务内标为 SENT。连续五次失败进入 FAILED，管理员可重置重试。未接入外部消息系统。

## 验证

在 material-management-system-app 下运行 `mvn -pl mms-material-service -am test "-Dtest=FlowServiceTest" "-Dsurefire.failIfNoSpecifiedTests=false"`。H2 测试使用八线程提交 80 次申请争抢 40 件库存，并验证同一用户的预约事务未提交时另一资源仍可领用。H2 测试调整了 MySQL 排序规则和建表选项。

本地演示启动后从仓库根目录运行 `python ops/flow_smoke.py --base http://127.0.0.1:19999/api`。默认地址为 http://127.0.0.1:25173/api。每次新增一个独立租户并保留验收记录。脚本检查五个并发领用请求、跨组织访问、版本冲突、采购验收重放、预约释放、工单分派及 分批发放、取消余量及 24 条站内事件。
