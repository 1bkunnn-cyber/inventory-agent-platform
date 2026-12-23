SET NAMES utf8mb4;
INSERT IGNORE INTO flow_tenant VALUES(1,'示范中心',1);
INSERT IGNORE INTO flow_member SELECT 1,id,IF(username='manager','ADMIN','MEMBER'),'总部' FROM users WHERE (id=1 AND username='manager') OR (id=2 AND username='staff');
INSERT IGNORE INTO flow_resource(id,tenantId,name,kind,total) VALUES(1,1,'办公耗材','STOCK',100),(2,1,'会议室 A','ROOM',1);
