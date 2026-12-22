# ACCEPTANCE: Employee-User 关联改造

## 验收清单

| # | 验收项 | 状态 | 说明 |
|---|--------|------|------|
| 1 | 数据库迁移SQL生成 | ✅ | `sql/migration_employee_user_bind.sql` |
| 2 | User.realName → position 重命名 | ✅ | Entity/DTO/Request/Service 全链路 |
| 3 | Employee 加 @OneToOne User 关联 | ✅ | employees.user_id 外键 |
| 4 | EmployeeDto 增强字段 | ✅ | userId/username/position/departmentName |
| 5 | 绑定/解绑接口 | ✅ | POST /api/employees/{id}/bind-user, unbind-user |
| 6 | 个人中心增强接口 | ✅ | GET /api/users/{id}/profile → UserProfileDto |
| 7 | 前端注册页 "真实姓名"→"岗位" | ✅ | userFields 配置更新 |
| 8 | 个人中心6字段展示 | ✅ | 账号/岗位/姓名/手机/部门/角色 + 绑定状态 |
| 9 | 员工管理页绑定功能 | ✅ | 绑定账号列 + 绑定/解绑按钮 |
| 10 | 物资页面 realName 兼容修复 | ✅ | 入库/出库/申请页面全部适配 |
| 11 | 全局realName引用清零 | ✅ | grep验证：0匹配 |
| 12 | 编译验证 | ⏳ | 待用户执行 mvn compile 验证 |

## 改动文件清单

### 后端 (mms-common + mms-user-service)
| 文件 | 改动类型 |
|------|---------|
| `mms-common/.../entity/User.java` | realName→position 字段重命名 |
| `mms-common/.../entity/Employee.java` | 新增 @OneToOne User 关联 |
| `mms-common/.../dto/UserDto.java` | realName→position |
| `mms-common/.../dto/EmployeeDto.java` | 新增 userId/username/position/departmentName |
| `mms-common/.../dto/UserProfileDto.java` | 🆕 个人中心专用DTO |
| `mms-common/.../request/UserRegisterRequest.java` | realName→position |
| `mms-common/.../request/BindUserRequest.java` | 🆕 绑定请求体 |
| `mms-user-service/.../repository/EmployeeRepository.java` | 新增 findByUserId |
| `mms-user-service/.../service/EmployeeService.java` | 新增4个方法签名 |
| `mms-user-service/.../service/impl/EmployeeServiceImpl.java` | 实现绑定/解绑/profile逻辑 |
| `mms-user-service/.../service/impl/UserServiceImpl.java` | register中realName→position |
| `mms-user-service/.../controller/EmployeeController.java` | 新增 bind/unbind 接口 |
| `mms-user-service/.../controller/UserController.java` | 新增 /profile 接口 |
| `mms-user-service/.../UserServiceApplication.java` | admin初始化 setPosition |
| `mms-common/.../entity/MaterialApplication.java` | getRealName→getPosition ×2 |
| `mms-common/.../entity/Feedback.java` | getRealName→getPosition ×2 |

### 前端 (material-management-system-vue)
| 文件 | 改动类型 |
|------|---------|
| `stores/user.ts` | realName→position + UserProfile接口 + fetchUserProfile |
| `stores/employee.ts` | Employee接口新增userId/username/position |
| `views/auth/RegisterView.vue` | 图标映射适配 position |
| `views/front/PersonalCenterView.vue` | 🔄 全面重写：6字段+绑定状态卡+双列布局 |
| `views/pages/EmployeeManage.vue` | 🔄 新增绑定账号列+绑定弹窗+解绑功能 |
| `views/pages/MaterialInboundManage.vue` | realName→position ×2 |
| `views/pages/MaterialIOutboundManage.vue` | realName→position ×2 |
| `views/pages/ApplicationManage.vue` | realName→position |

### 数据库
| 文件 | 说明 |
|------|------|
| `sql/migration_employee_user_bind.sql` | 🆕 迁移脚本（执行前需备份） |

## 下一步
1. **执行SQL迁移**：在MySQL中运行 `migration_employee_user_bind.sql`
2. **编译后端**：`mvn clean compile -pl mms-common,mms-user-service`
3. **启动服务**：按顺序启动 Nacos → Gateway → UserService
4. **前端启动**：`npm run dev`
5. **功能测试**：
   - 注册新用户，确认"岗位"字段正常
   - 个人中心展示6个字段
   - 员工管理页绑定/解绑操作