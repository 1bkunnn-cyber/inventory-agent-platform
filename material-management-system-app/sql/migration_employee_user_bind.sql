-- Employee-User 关联改造迁移脚本
-- 执行前请备份数据库

-- 1. users表：real_name 列重命名为 position（语义：岗位/职位）
ALTER TABLE users CHANGE COLUMN real_name position VARCHAR(255) NULL COMMENT '岗位/职位名称';

-- 2. employees表：新增 user_id 外键，关联 users.id（1对1）
ALTER TABLE employees ADD COLUMN user_id BIGINT NULL COMMENT '绑定的用户ID';
ALTER TABLE employees ADD CONSTRAINT fk_employee_user 
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE SET NULL;

-- 3. 为 user_id 创建索引，加速按用户查询员工
CREATE INDEX idx_employee_user_id ON employees(user_id);