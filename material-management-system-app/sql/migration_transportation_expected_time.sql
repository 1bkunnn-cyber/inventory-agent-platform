-- 运输任务增加预计到达时间字段
-- 用于定时任务自动释放到期车辆

ALTER TABLE transportations
  ADD COLUMN expected_finish_time DATETIME NULL COMMENT '预计到达时间，到期后自动释放车辆' AFTER destination;
