# ALIGNMENT: Employee-User 关联 + realName→position 重命名 + 个人中心增强

## 项目背景
分布式应急物资管理系统（Spring Cloud Alibaba + Vue3），当前 User 和 Employee 完全独立无关联，User.realName 语义模糊，个人中心信息展示过于简陋。

## 原始需求
1. Employee 与 User 建立 1对1 关联（方案A：employees表加user_id）
2. User.realName 字段重命名为 position（岗位）
3. 个人中心增强：展示完整员工+用户信息
4. 员工管理页面增加绑定/解绑用户操作

## 范围边界
### ✅ 包含
- employees 表新增 user_id 外键字段
- users 表 real_name 列重命名为 position
- Entity/DTO/Request 层适配
- Service/Controller 新增绑定解绑接口
- 前端：注册页、个人中心、员工管理页改造
- 数据库迁移SQL脚本

### ❌ 不包含
- 物资申请/反馈模块的申请人姓名来源调整（后续迭代）
- 用户认证流程变更
- 权限模型变更

## 涉及微服务
- **mms-user-service**（主改动）：User、Employee 的 Entity/Service/Controller/Repository
- **mms-common**：DTO、Request、Entity
- **material-management-system-vue**（前端）

## 现有项目理解
- User实体：id, username, realName(→position), password, role
- Employee实体：id, name, phone, createTime, department(ManyToOne)
- 个人中心仅展示3个字段：username, realName, role
- 注册页使用 userFields 配置动态表单，realName 标签为"真实姓名"
- 员工管理页有CRUD，但无用户绑定功能

## 非功能约束
- 兼容现有数据：ALTER TABLE 迁移，不丢数据
- 接口响应格式保持 ResponseMessage 统一结构
- 前端保持 Element Plus + Pinia 技术栈一致

## 验收标准
1. 数据库迁移成功，employees.user_id 外键建立
2. users.real_name 已改名为 position，注册接口正常
3. Employee 可绑定/解绑 User，接口幂等安全
4. 个人中心展示：账号、岗位、姓名、手机、部门、角色
5. 员工管理页可查看/操作绑定状态
6. 编译通过，无报错