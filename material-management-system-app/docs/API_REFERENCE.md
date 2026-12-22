# API 接口文档

基础 URL: `http://localhost:9999` (网关地址)

## 1. 通用响应格式

所有 API 均统一返回 JSON 格式的数据，结构如下：

```json
{
  "code": 200,             // 状态码: 200 表示成功，非 200 表示失败
  "message": "操作成功",    // 响应消息: 对操作结果的描述
  "data": { ... }          // 业务数据: 具体的返回对象或列表
}
```

### 常见状态码
- **200**: 请求成功
- **400**: 请求参数错误
- **401**: 未授权 (未登录或 Token 过期)
- **403**: 禁止访问 (无权限)
- **404**: 资源不存在
- **500**: 服务器内部错误

## 2. 用户服务 (User Service)
**服务端口**: 8081
**路由前缀**: `/api/users`, `/api/departments`, `/api/employees`, `/api/permissions`

### 1.1 用户管理 (`/api/users`)
- **POST /api/users/login**
    - 描述: 用户登录
    - 请求体: `UserLoginRequest` (username, password)
    - 响应: `UserDto` (包含 token)
- **POST /api/users/register**
    - 描述: 用户注册
    - 请求体: `UserRegisterRequest`
    - 响应: `UserDto`
- **PUT /api/users/password**
    - 描述: 修改密码
    - 请求体: `UserUpdateRequest`
    - 响应: `UserDto`
- **GET /api/users/{id}**
    - 描述: 获取用户详情
    - 参数: `id` (用户 ID)
    - 响应: `UserDto`
- **GET /api/users**
    - 描述: 获取所有用户列表
    - 响应: `List<UserDto>`

### 1.2 部门管理 (`/api/departments`)
- **GET /api/departments**
    - 描述: 获取部门列表
    - 响应: `List<DepartmentDto>`
- **GET /api/departments/{id}**
    - 描述: 获取部门详情
    - 参数: `id` (部门 ID)
    - 响应: `DepartmentDto`
- **POST /api/departments**
    - 描述: 创建部门
    - 请求体: `DepartmentRequest`
    - 响应: `null`
- **PUT /api/departments**
    - 描述: 更新部门信息
    - 请求体: `DepartmentRequest`
    - 响应: `null`
- **DELETE /api/departments/{id}**
    - 描述: 删除部门
    - 参数: `id` (部门 ID)
    - 响应: `null`

### 1.3 员工管理 (`/api/employees`)
- **GET /api/employees**
    - 描述: 获取员工列表
    - 响应: `List<EmployeeDto>`
- **GET /api/employees/{id}**
    - 描述: 获取员工详情
    - 参数: `id` (员工 ID)
    - 响应: `EmployeeDto`
- **POST /api/employees**
    - 描述: 添加员工
    - 请求体: `EmployeeRequest`
    - 响应: `EmployeeDto`
- **PUT /api/employees**
    - 描述: 更新员工信息
    - 请求体: `EmployeeRequest`
    - 响应: `EmployeeDto`
- **DELETE /api/employees/{id}**
    - 描述: 删除员工
    - 参数: `id` (员工 ID)
    - 响应: `EmployeeDto`

### 1.4 权限管理 (/api/permissions)
- **GET /api/permissions**
    - 描述: 获取所有权限配置
    - 响应: `List<PermissionDto>`
- **PUT /api/permissions**
    - 描述: 更新用户权限
    - 请求体: `PermissionUpdateRequest` (userId, permissions列表)
    - 响应: `List<PermissionDto>`

---

## 2. 物资服务 (Material Service)
**服务端口**: 8083
**路由前缀**: `/api/materials`, `/api/material-types`, `/api/material-inbounds`, `/api/material-outbounds`, `/api/material-applications`

### 2.1 物资管理 (`/api/materials`)
- **GET /api/materials**
    - 描述: 获取物资列表
    - 响应: `List<MaterialDto>`
- **GET /api/materials/{id}**
    - 描述: 获取物资详情
    - 参数: `id` (物资 ID)
    - 响应: `MaterialDto`
- **POST /api/materials**
    - 描述: 创建物资
    - 请求体: `MaterialRequest`
    - 响应: `MaterialDto`
- **PUT /api/materials**
    - 描述: 更新物资信息
    - 请求体: `MaterialRequest`
    - 响应: `MaterialDto`
- **DELETE /api/materials/{id}**
    - 描述: 删除物资
    - 参数: `id` (物资 ID)
    - 响应: `MaterialDto`

### 2.2 物资类型 (`/api/material-types`)
- **GET /api/material-types**
    - 描述: 获取物资类型列表
    - 响应: `List<MaterialTypeDto>`
- **GET /api/material-types/{id}**
    - 描述: 获取物资类型详情
    - 参数: `id` (类型 ID)
    - 响应: `MaterialTypeDto`
- **POST /api/material-types**
    - 描述: 创建物资类型
    - 请求体: `MaterialTypeRequest`
    - 响应: `MaterialTypeDto`
- **PUT /api/material-types**
    - 描述: 更新物资类型
    - 请求体: `MaterialTypeRequest`
    - 响应: `MaterialTypeDto`
- **DELETE /api/material-types/{id}**
    - 描述: 删除物资类型
    - 参数: `id` (类型 ID)
    - 响应: `MaterialTypeDto`

### 2.3 物资申请 (`/api/material-applications`)
- **GET /api/material-applications**
    - 描述: 获取申请列表
    - 响应: `List<MaterialApplicationDto>`
- **GET /api/material-applications/{id}**
    - 描述: 获取申请详情
    - 参数: `id` (申请 ID)
    - 响应: `MaterialApplicationDto`
- **POST /api/material-applications**
    - 描述: 提交申请
    - 请求体: `MaterialApplicationCreateRequest`
    - 响应: `MaterialApplicationDto`
- **PUT /api/material-applications**
    - 描述: 更新申请
    - 请求体: `MaterialApplicationUpdateRequest`
    - 响应: `MaterialApplicationDto`
- **PUT /api/material-applications/review**
    - 描述: 审核申请
    - 请求体: `MaterialApplicationReviewRequest`
    - 响应: `MaterialApplicationDto`
- **DELETE /api/material-applications/{id}**
    - 描述: 删除申请
    - 参数: `id` (申请 ID)
    - 响应: `null`

### 2.4 入库管理 (`/api/material-inbounds`)
- **GET /api/material-inbounds**
    - 描述: 获取入库记录列表
    - 响应: `List<MaterialInboundDto>`
- **GET /api/material-inbounds/{id}**
    - 描述: 获取入库记录详情
    - 参数: `id` (记录 ID)
    - 响应: `MaterialInboundDto`
- **POST /api/material-inbounds**
    - 描述: 创建入库单
    - 请求体: `MaterialInboundRequest`
    - 响应: `MaterialInboundDto`
- **PUT /api/material-inbounds**
    - 描述: 更新入库单
    - 请求体: `MaterialInboundRequest`
    - 响应: `MaterialInboundDto`
- **PUT /api/material-inbounds/review**
    - 描述: 审核入库单
    - 请求体: `MaterialInboundReviewRequest`
    - 响应: `MaterialInboundDto`
- **DELETE /api/material-inbounds/{id}**
    - 描述: 删除入库记录
    - 参数: `id` (记录 ID)
    - 响应: `null`

### 2.5 出库管理 (`/api/material-outbounds`)
- **GET /api/material-outbounds**
    - 描述: 获取出库记录列表
    - 响应: `List<MaterialOutboundDto>`
- **GET /api/material-outbounds/{id}**
    - 描述: 获取出库记录详情
    - 参数: `id` (记录 ID)
    - 响应: `MaterialOutboundDto`
- **POST /api/material-outbounds**
    - 描述: 创建出库单
    - 请求体: `MaterialOutboundRequest`
    - 响应: `MaterialOutboundDto`
- **PUT /api/material-outbounds**
    - 描述: 更新出库单
    - 请求体: `MaterialOutboundRequest`
    - 响应: `MaterialOutboundDto`
- **PUT /api/material-outbounds/review**
    - 描述: 审核出库单
    - 请求体: `MaterialOutboundReviewRequest`
    - 响应: `MaterialOutboundDto`
- **DELETE /api/material-outbounds/{id}**
    - 描述: 删除出库记录
    - 参数: `id` (记录 ID)
    - 响应: `null`

---

## 3. 系统服务 (System Service)
**服务端口**: 8082
**路由前缀**: `/api/warehouses`, `/api/vehicles`, `/api/transportations`, `/api/announcements`, `/api/news`, `/api/feedbacks`

### 3.1 仓库管理 (`/api/warehouses`)
- **GET /api/warehouses**
    - 描述: 获取仓库列表
    - 响应: `List<WarehouseDto>`
- **GET /api/warehouses/{id}**
    - 描述: 获取仓库详情
    - 参数: `id` (仓库 ID)
    - 响应: `WarehouseDto`
- **POST /api/warehouses**
    - 描述: 创建仓库
    - 请求体: `WarehouseRequest`
    - 响应: `WarehouseDto`
- **PUT /api/warehouses**
    - 描述: 更新仓库信息
    - 请求体: `WarehouseRequest`
    - 响应: `WarehouseDto`
- **DELETE /api/warehouses/{id}**
    - 描述: 删除仓库
    - 参数: `id` (仓库 ID)
    - 响应: `null`

### 3.2 车辆管理 (`/api/vehicles`)
- **GET /api/vehicles**
    - 描述: 获取车辆列表
    - 响应: `List<VehicleDto>`
- **GET /api/vehicles/{id}**
    - 描述: 获取车辆详情
    - 参数: `id` (车辆 ID)
    - 响应: `VehicleDto`
- **POST /api/vehicles**
    - 描述: 添加车辆
    - 请求体: `VehicleRequest`
    - 响应: `VehicleDto`
- **PUT /api/vehicles**
    - 描述: 更新车辆信息
    - 请求体: `VehicleRequest`
    - 响应: `VehicleDto`
- **DELETE /api/vehicles/{id}**
    - 描述: 删除车辆
    - 参数: `id` (车辆 ID)
    - 响应: `VehicleDto`

### 3.3 运输管理 (`/api/transportations`)
- **GET /api/transportations**
    - 描述: 获取运输记录列表
    - 响应: `List<TransportationDto>`
- **GET /api/transportations/{id}**
    - 描述: 获取运输记录详情
    - 参数: `id` (记录 ID)
    - 响应: `TransportationDto`
- **POST /api/transportations**
    - 描述: 创建运输任务
    - 请求体: `TransportationRequest`
    - 响应: `TransportationDto`
- **PUT /api/transportations**
    - 描述: 更新运输任务
    - 请求体: `TransportationRequest`
    - 响应: `TransportationDto`
- **DELETE /api/transportations/{id}**
    - 描述: 删除运输记录
    - 参数: `id` (记录 ID)
    - 响应: `null`

### 3.4 公告管理 (`/api/announcements`)
- **GET /api/announcements**
    - 描述: 获取公告列表
    - 响应: `List<AnnouncementDto>`
- **GET /api/announcements/{id}**
    - 描述: 获取公告详情
    - 参数: `id` (公告 ID)
    - 响应: `AnnouncementDto`
- **POST /api/announcements**
    - 描述: 发布公告
    - 请求体: `AnnouncementRequest`
    - 响应: `AnnouncementDto`
- **PUT /api/announcements**
    - 描述: 更新公告
    - 请求体: `AnnouncementRequest`
    - 响应: `AnnouncementDto`
- **DELETE /api/announcements/{id}**
    - 描述: 删除公告
    - 参数: `id` (公告 ID)
    - 响应: `null`

### 3.5 新闻资讯 (`/api/news`)
- **GET /api/news**
    - 描述: 获取新闻列表
    - 响应: `List<NewsDto>`
- **GET /api/news/{id}**
    - 描述: 获取新闻详情
    - 参数: `id` (新闻 ID)
    - 响应: `NewsDto`
- **GET /api/news/search**
    - 描述: 搜索新闻
    - 参数: `q` (查询关键字)
    - 响应: `List<NewsDto>`
- **POST /api/news**
    - 描述: 发布新闻
    - 请求体: `NewsRequest`
    - 响应: `NewsDto`
- **PUT /api/news**
    - 描述: 更新新闻
    - 请求体: `NewsRequest`
    - 响应: `NewsDto`
- **DELETE /api/news/{id}**
    - 描述: 删除新闻
    - 参数: `id` (新闻 ID)
    - 响应: `NewsDto`

### 3.6 反馈管理 (`/api/feedbacks`)
- **GET /api/feedbacks**
    - 描述: 获取反馈列表
    - 响应: `List<FeedbackDto>`
- **GET /api/feedbacks/{id}**
    - 描述: 获取反馈详情
    - 参数: `id` (反馈 ID)
    - 响应: `FeedbackDto`
- **POST /api/feedbacks**
    - 描述: 提交反馈
    - 请求体: `FeedbackCreateRequest`
    - 响应: `FeedbackDto`
- **PUT /api/feedbacks/reply**
    - 描述: 回复反馈
    - 请求体: `FeedbackReplyRequest`
    - 响应: `FeedbackDto`
- **DELETE /api/feedbacks/{id}**
    - 描述: 删除反馈
    - 参数: `id` (反馈 ID)
    - 响应: `null`
