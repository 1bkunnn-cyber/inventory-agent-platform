# 智能库存管理平台架构与代码审查

本文记录早期架构审查，当前实现见[集成验收](portfolio.md)。覆盖 Maven 五模块、133 个 Java 文件的结构与关键调用点、Vue 路由与业务页面、SQL 快照、配置和本机启动方式。重点核对身份、库存、运输、文件和缓存。只读核实本机 MySQL 的出入库唯一索引与 CHECK 约束。下文的竞态为代码推演，未对旧库做写入或并发实验。文件名后为基线行号。

## 系统边界

~~~mermaid
flowchart LR
 V[Vue / Axios] --> G[Gateway 9999]
 G --> U[用户 8081]
 G --> M[物资 8083]
 G --> S[系统 8082]
 S -->|反馈 Feign| U
 U --> R[(Redis)]
 U --> D[(共享 MySQL 15 表)]
 M --> D
 S --> D
 S --> F[本地 uploads]
~~~

- plugins/axios.js 指向 localhost:9999，router/index.js 71–114 约束页面。网关解析 JWT 并转发用户与角色。默认使用 Nacos 和 lb 路由，早期本机启动脚本 用静态实例，关闭 Nacos、Sentinel 和自动改表。
- 用户模块管账号、员工、部门与权限。物资模块管分类、库存、领用与出入库。系统模块同时管仓库、运输、车辆、公告、新闻、反馈和文件。mms-common 共享 JPA 实体、请求、DTO、异常、缓存和 Feign 接口。
- MaterialApplicationServiceImpl:72 直接查用户，MaterialServiceImpl:53–56 查仓库，WarehouseRepository:11 反查物资，反馈又远程查用户。实体和数据库变动影响多个服务。先划分表的写入归属，跨域读取用 ID 和只读投影，保留库存事务边界。
- Material 一行绑定一个仓库，物资编号唯一。若需要同一 SKU 多仓，拆分商品档案和按仓库、SKU 唯一的余额。禁止通过修改仓库直接转移有库存的物资。

## P0 · 优先修复

### 01 身份与权限

AuthGlobalFilter:59–70、97–102 的管理员规则只覆盖权限修改。UserController:49–52 和 UserServiceImpl:75–82 用请求 ID 改密，未见当前主体与原密码校验。FeedbackController:49–53、FeedbackServiceImpl:83–111 依请求中的回复人查询角色。申请人和出入库操作人也来自请求，现有自审判断依赖这些身份正确。

服务层校验动作、对象和归属。本人改密从可信身份取 ID 并校验原密码，管理重置独立授权留痕。代办分别记录操作者和受益人。对员工、审核员、管理员建立允许与拒绝用例。

### 02 一张单可能多次影响库存

MaterialRepository:17–22 已有余量条件扣减，应保留。MaterialApplicationServiceImpl:126–177 事务内先读待审，再扣减，再查关联出库。InboundServiceImpl:92–118、OutboundServiceImpl:110–142 也先读状态再更新库存。未见单据版本或锁。本机 stock_outs 只有主键唯一。

期初 20，同一申请领 6。两事务都读到待审，第一笔扣到 14，第二笔等待余额行后仍满足条件，可再扣到 8。即使第二笔发现已有出库并跳过插入，也不会自动撤销扣减。视隔离和查询时点也可能产生两张出库。正确结果为 14、一张出库、一笔负向流水。仅添加唯一索引仍需处理跳过插入的分支。

审批、编辑、删除统一先锁单再判状态，流水按来源唯一，任一步失败整体回滚。通过与拒绝并发只能有一个终态。

### 03 非法数量

MaterialInboundRequest:12 和 MaterialOutboundRequest:12 用 int，创建及修改未见正数验证，实际库未见 CHECK。负数会反向记账，漏传可能为零。改用 Integer、非空和正数校验，限定上限，审批复核历史单据，清洗后补数据库约束。

### 04 资料编辑覆盖余额

MaterialManage.vue:348 提交数量，MaterialRequest:14 包含数量，MaterialServiceImpl:51、65 全量复制。旧页面保存名称可能覆盖最新余额。普通编辑移除数量、创建时间和 ID 映射，使用定向更新防止 JPA 将旧值写回。期初、盘点走专用单据。

### 05 旧运输单误释放新任务车辆

TransportationRepository:10、TransportationAutoReleaseTask:27–39 按历史预计结束时间和车辆当前状态查询。Transportation:16–24 无完成标记。TransportationServiceImpl:111–124 删除也仅看车的状态。A 到期后 B 复用车辆，下一轮仍可命中 A 并释放 B。增加当前任务归属和终态，按任务 ID 条件释放，历史单删除不得改变当前占用。

## P1 · 一致性与工程质量

|编号|证据和影响|建议|
|---|---|---|
|06 单号|InboundServiceImpl:48–63 两次保存共享 TEMP-IN，实际入库号唯一，创建无外层事务。中断可能留下占位。OutboundServiceImpl:41–65 手工号和 MaterialApplicationServiceImpl:162 生成号可能冲突。|先查重复和占位，再改为服务端生成、单次保存、数据库唯一。|
|07 申请口径|ApplicationManage.vue:391–399 编辑时加回原申请量，服务端待审并未预占。库存 5、原申请 4、改为 8 时前端可能放行而后端拒绝。Material:39 与 MaterialManage.vue:224 重复定义阈值。|统一按全量检查，审批时最终扣减，后端提供预警和状态。|
|08 车辆双占|TransportationServiceImpl:39–64 先读可用再保存，换车也有竞争。VehicleServiceImpl:38、50 全量复制。|条件占用，换车按固定顺序锁车，资料编辑排除运行状态。|
|09 文件|FileServiceImpl:24–34 创建 ./uploads/，写入直接拼接 user.dir 与 ./uploads/。FileController:25、49 从规范化目录读，配置返回 localhost:8082。|路径含义不一致。共用一个 Path，生成存储名，限制大小类型，返回网关相对地址，验证重启后读取。|
|10 缓存|UserServiceImpl:37–43 兼容明文，86–95 缓存 User 和全列表。User:20 含密码，RedisConfig:37–39 为 JSON 和一小时 TTL。UserDto 不含密码。|缓存可能携带敏感字段，未读取实际缓存。改为安全投影，取消全表缓存，旧账号迁移后移除明文分支。|
|11 权限与绑定|FeedbackServiceImpl:111–128 为单次判断拉取全量权限。EmployeeServiceImpl:70–84 绑定先查后写，SQL 快照未见 employees.user_id 唯一。|按主体和动作查询，敏感操作依赖失败时拒绝。确认一对一规则后添加约束。|
|12 查询|MaterialApplicationServiceImpl:42–49 全量读取后排序，MaterialApplication:60 起转换关联。多个列表 findAll。|分页投影，稳定排序，计数验证潜在 N+1。未实测耗时。|
|13 配置|业务服务默认 ddl-auto=update，管理端点配置暴露全部，配置含数据库口令和 JWT 密钥项。GlobalExceptionHandler:39–52 将完整性异常统一报重复，通用异常返回原消息。|公开展示前移出并轮换使用过的凭据，仅用脱敏种子库，收窄管理端点。区分外键与重复，未知错误返回追踪号。|
|14 测试与启动|未找到 Git 跟踪的 src/test、前端 spec/test 文件，package.json 无测试脚本。早期启动脚本依赖旧目录 Redis，端口占用即跳过。|补隔离测试、迁移、就绪验证和退出机制。跳过测试的构建与健康检查无法证明业务正确。|

## 范围与决策

沿用审批即出库、待审不预占。管理员代办范围、是否分开发货、超时是否自动完结和历史保留期需确认。公告、新闻、部门等基础 CRUD 已做结构审阅，未逐接口回归。没有逐行验收全部页面、扫描历史提交或测试外网可达性。后续落地情况见[集成验收](portfolio.md)。
