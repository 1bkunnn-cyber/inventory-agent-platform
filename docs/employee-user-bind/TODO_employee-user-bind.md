# TODO: Employee-User 关联改造 - 待办与后续

## ⚠️ 必须执行（启动前）

### 1. 执行数据库迁移
```bash
# 在 MySQL 中执行以下脚本：
# 文件路径: material-management-system-app/sql/migration_employee_user_bind.sql
# ⚠️ 执行前请先备份数据库！
```

### 2. 编译验证
```bash
# 后端编译
cd material-management-system-app
mvn clean compile

# 前端编译
cd material-management-system-vue
npm run build
```

### 3. 测试清单
- [ ] 注册新用户，确认"岗位"字段正常显示和提交
- [ ] 登录后进入个人中心，确认6个字段正确展示
- [ ] 员工管理页：添加员工 → 绑定账号 → 确认列表显示绑定状态
- [ ] 员工管理页：解绑账号 → 确认恢复为"未绑定"
- [ ] 物资入库/出库页面：操作人下拉框正常显示岗位名称
- [ ] 申请页面：申请人下拉框正常显示

---

## 📋 可选优化（后续迭代）

### 功能增强
- [ ] 个人中心增加"修改个人信息"功能（编辑姓名/手机需通过管理员审批？）
- [ ] 员工管理页支持按绑定状态筛选
- [ ] 绑定时增加权限控制（只有MANAGER可操作绑定）
- [ ] 用户注册时自动创建对应Employee记录（可选流程）

### 数据一致性
- [ ] 物资申请的 applicantName 来源改为 Employee.name（当前仍用 User.position）
- [ ] 反馈的 submitterName 来源优化（同上）
- [ ] 考虑增加审计日志：谁在什么时候绑定/解绑了哪个员工

### 性能优化
- [ ] Employee列表接口 N+1 查询优化（当前 convert() 中懒加载 user/dept 可能触发多次查询）
- [ ] 个人中心 profile 接口加 Redis 缓存

### 文档更新
- [ ] `docs/DATABASE_DESIGN.md` 更新 users 表结构描述
- [ ] API文档补充新接口说明
- [ ] 更新数据模型图与 ER 图