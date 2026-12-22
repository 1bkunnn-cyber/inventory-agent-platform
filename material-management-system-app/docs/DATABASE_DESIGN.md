# 数据库设计文档

本系统使用 MySQL 作为主要数据库。以下是基于实体类代码 (`org.mms.pojo.entity`) 推导出的详细数据库表结构设计。

## 1. 系统与用户管理

### 1.1 `users` (用户表)
存储系统用户的基本信息及登录凭证。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| username | VARCHAR(255) | 是 | 用户名 (唯一) | `username` |
| real_name | VARCHAR(255) | 否 | 真实姓名 | `realName` |
| password | VARCHAR(255) | 是 | 加密后的密码 | `password` |
| role | VARCHAR(255) | 否 | 用户角色 (如: ADMIN, USER) | `role` |

### 1.2 `permission` (权限表)
存储用户的特定权限配置。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| user_id | BIGINT | 是 | 外键: 关联 `users.id` | `userId` |
| permission_key | VARCHAR(255) | 是 | 权限标识键 | `permissionKey` |

### 1.3 `departments` (部门表)
存储公司的部门架构信息。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| name | VARCHAR(255) | 否 | 部门名称 | `name` |
| description | VARCHAR(255) | 否 | 部门描述 | `description` |
| create_time | DATETIME | 否 | 创建时间 | `createTime` |

### 1.4 `employees` (员工表)
存储员工的基本信息及其所属部门。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| name | VARCHAR(255) | 否 | 员工姓名 | `name` |
| phone | VARCHAR(255) | 否 | 联系电话 | `phone` |
| department_id | BIGINT | 否 | 外键: 关联 `departments.id` | `department` |
| create_time | DATETIME | 否 | 创建时间 | `createTime` |

---

## 2. 物资管理

### 2.1 `material_types` (物资类型表)
定义物资的分类标准。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| type_number | VARCHAR(255) | 否 | 类型编码 | `typeNumber` |
| name | VARCHAR(255) | 否 | 类型名称 | `name` |
| description | VARCHAR(255) | 否 | 类型描述 | `description` |
| create_time | DATETIME | 否 | 创建时间 | `createTime` |

### 2.2 `warehouses` (仓库表)
管理物资存放的物理仓库信息。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| name | VARCHAR(255) | 否 | 仓库名称 | `name` |
| create_time | DATETIME | 否 | 创建时间 | `createTime` |

### 2.3 `materials` (物资表)
核心表，存储物资的详细信息、库存及关联信息。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| material_number | VARCHAR(255) | 否 | 物资编码 | `materialNumber` |
| name | VARCHAR(255) | 否 | 物资名称 | `name` |
| quantity | INT | 是 | 当前库存数量 | `quantity` |
| status | VARCHAR(255) | 否 | 状态 | `status` |
| material_type_id | BIGINT | 否 | 外键: 关联 `material_types.id` | `materialType` |
| warehouse_id | BIGINT | 是 | 外键: 关联 `warehouses.id` | `warehouse` |
| create_time | DATETIME | 否 | 创建时间 | `createTime` |

### 2.4 `material_applications` (物资申请表)
记录员工发起的物资领用或采购申请。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| material_id | BIGINT | 是 | 外键: 关联 `materials.id` | `material` |
| quantity | INT | 是 | 申请数量 | `quantity` |
| apply_reason | VARCHAR(500) | 否 | 申请原因 | `applyReason` |
| status | VARCHAR(20) | 是 | 状态 (待审核, 通过, 未通过) | `status` |
| applicant_id | BIGINT | 是 | 外键: 关联 `users.id` (申请人) | `applicant` |
| reviewer_id | BIGINT | 否 | 外键: 关联 `users.id` (审核人) | `reviewer` |
| review_comments | VARCHAR(500) | 否 | 审核意见 | `reviewComments` |
| create_time | DATETIME | 是 | 创建时间 | `createTime` |
| review_time | DATETIME | 否 | 审核时间 | `reviewTime` |

---

## 3. 库存操作

### 3.1 `stock_ins` (入库记录表)
记录物资的入库流水。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| inbound_number | VARCHAR(255) | 否 | 入库单号 | `inboundNumber` |
| material_id | BIGINT | 否 | 外键: 关联 `materials.id` | `material` |
| quantity | INT | 是 | 入库数量 | `quantity` |
| status | VARCHAR(255) | 否 | 状态 | `status` |
| operator_id | BIGINT | 否 | 外键: 关联 `users.id` (操作员) | `operator` |
| reviewer_id | BIGINT | 否 | 外键: 关联 `users.id` (审核员) | `reviewer` |
| inbound_time | DATETIME | 否 | 入库时间 | `inboundTime` |
| expiration_date | DATE | 否 | 过期日期 | `expirationDate` |

### 3.2 `stock_outs` (出库记录表)
记录物资的出库流水。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| outbound_number | VARCHAR(255) | 否 | 出库单号 | `outboundNumber` |
| material_id | BIGINT | 否 | 外键: 关联 `materials.id` | `material` |
| quantity | INT | 是 | 出库数量 | `quantity` |
| status | VARCHAR(255) | 否 | 状态 | `status` |
| operator_id | BIGINT | 否 | 外键: 关联 `users.id` (操作员) | `operator` |
| reviewer_id | BIGINT | 否 | 外键: 关联 `users.id` (审核员) | `reviewer` |
| outbound_time | DATETIME | 否 | 出库时间 | `outboundTime` |

---

## 4. 通告与反馈

### 4.1 `announcements` (公告表)
系统发布的公告信息。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| title | VARCHAR(255) | 否 | 标题 | `title` |
| content | VARCHAR(255) | 否 | 内容 | `content` |
| create_time | DATETIME | 否 | 发布时间 | `createTime` |

### 4.2 `news` (新闻资讯表)
系统发布的新闻资讯。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| title | VARCHAR(255) | 否 | 标题 | `title` |
| content | TEXT | 否 | 内容 (支持长文本) | `content` |
| cover_url | VARCHAR(255) | 否 | 封面图片 URL | `coverUrl` |
| create_time | DATETIME | 否 | 发布时间 | `createTime` |

### 4.3 `feedbacks` (反馈表)
用户提交的意见反馈及回复。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| content | TEXT | 是 | 反馈内容 | `content` |
| submitter_id | BIGINT | 是 | 外键: 关联 `users.id` (提交人) | `submitter` |
| create_time | DATETIME | 是 | 提交时间 | `createTime` |
| reply | TEXT | 否 | 回复内容 | `reply` |
| replier_id | BIGINT | 否 | 外键: 关联 `users.id` (回复人) | `replier` |
| reply_time | DATETIME | 否 | 回复时间 | `replyTime` |

---

## 5. 运输与车辆

### 5.1 `vehicles` (车辆表)
管理公司的运输车辆。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| vehicle_id | VARCHAR(255) | 否 | 车辆编号 | `vehicleId` |
| brand | VARCHAR(255) | 否 | 品牌 | `brand` |
| model | VARCHAR(255) | 否 | 型号 | `model` |
| license_plate | VARCHAR(255) | 否 | 车牌号 | `licensePlate` |
| status | VARCHAR(255) | 否 | 状态 (可用, 使用中, 维修中) | `status` |
| create_time | DATETIME | 否 | 创建时间 | `createTime` |

### 5.2 `transportations` (运输记录表)
记录车辆的运输任务。

| 字段名 | 类型 | 必填 | 描述 | 对应实体属性 |
|--------|------|------|-------------|--------------|
| id | BIGINT | 是 | 主键 ID (自增) | `id` |
| vehicle_id | BIGINT | 是 | 外键: 关联 `vehicles.id` | `vehicle` |
| destination | VARCHAR(255) | 否 | 目的地 | `destination` |
| create_time | DATETIME | 否 | 创建时间 | `createTime` |

---

## 6. 表关系图示 (ER 关系)

### 核心业务关系
- **物资归属**: `warehouses` (1) -> (N) `materials`
- **物资分类**: `material_types` (1) -> (N) `materials`
- **物资流转**:
    - `materials` (1) -> (N) `stock_ins`
    - `materials` (1) -> (N) `stock_outs`
    - `materials` (1) -> (N) `material_applications`

### 组织架构关系
- **部门人员**: `departments` (1) -> (N) `employees`

### 用户关联
- **用户权限**: `users` (1) -> (N) `permission`
- **业务操作**:
    - `users` (申请人/审核人) -> `material_applications`
    - `users` (操作员/审核员) -> `stock_ins`
    - `users` (操作员/审核员) -> `stock_outs`
    - `users` (提交人/回复人) -> `feedbacks`

### 运输管理
- **车辆调度**: `vehicles` (1) -> (N) `transportations`
