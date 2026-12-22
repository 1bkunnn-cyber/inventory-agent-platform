-- 物资申请紧急程度迁移脚本
ALTER TABLE material_applications ADD COLUMN urgency VARCHAR(10) NOT NULL DEFAULT '普通' COMMENT '紧急程度: 普通/紧急' AFTER status;