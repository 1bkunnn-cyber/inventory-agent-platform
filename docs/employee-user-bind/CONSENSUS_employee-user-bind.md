# CONSENSUS: Employee-User 关联改造

## 需求描述
实现 Employee↔User 1对1关联，User.realName→position 重命名，个人中心增强展示。

## 技术方案
### 数据库变更
```sql
-- 1. users表：real_name → position
ALTER TABLE users CHANGE COLUMN real_name position VARCHAR(255);

-- 2. employees表：新增 user_id 外键
ALTER TABLE employees ADD COLUMN user_id BIGINT NULL;
ALTER TABLE employees ADD CONSTRAINT fk_employee_user 
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE SET NULL;
```

### Entity 变更
- User: `realName` → `position`（字段重命名）
- Employee: 新增 `@OneToOne private User user;` + `@JoinColumn(name = "user_id")`

### DTO/Request 变更
- UserDto: `realName` → `position`
- UserRegisterRequest: `realName` → `position`
- EmployeeDto: 新增 userId, username, position, departmentName 字段

### 新增接口
| 方法 | 路径 | 说明 |
|------|------|------|
| POST | /api/employees/{employeeId}/bind-user | 绑定用户到员工 |
| POST | /api/employees/{employeeId}/unbind-user | 解绑用户 |
| GET | /api/users/{id}/profile | 个人中心增强信息 |

### 前端变更
- RegisterView: "真实姓名" → "岗位"
- PersonalCenterView: 扩展为6字段 + 绑定操作区
- EmployeeManage.vue: 列表加"绑定账号"列 + 操作按钮

## 任务边界
仅改动 mms-user-service、mms-common、前端Vue，不涉及物资申请/反馈模块。

## 验收标准
同 ALIGNMENT 文档中定义的6条验收标准。