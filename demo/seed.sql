SET NAMES utf8mb4;
INSERT INTO users(id,username,password,role,position) VALUES
(1,'manager','$2b$12$ebed52Jp234xAeqYQ7wH5eb.jRQbILzbSlo7q4/ZF7YRTkJyUUQte','MANAGER','仓储主管'),(2,'staff','$2b$12$ebed52Jp234xAeqYQ7wH5eb.jRQbILzbSlo7q4/ZF7YRTkJyUUQte','EMPLOYEE','领用专员');
INSERT INTO warehouses(id,name,create_time) VALUES (1,'中心仓',NOW()),(2,'工程备件仓',NOW());
INSERT INTO material_types(id,type_number,name,create_time) VALUES
(1,'IT','信息设备',NOW()),(2,'ELEC','电子元件',NOW()),(3,'TOOL','工具耗材',NOW());
INSERT INTO vehicles(vehicle_id,license_plate,brand,model,status,create_time)
VALUES ('V001','演示001','仓内物流','轻型货车','可用',NOW());
INSERT INTO materials(id,material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES (1,'M-0001','千兆交换机',86,'AVAILABLE',1,1,NOW()-INTERVAL 1 DAY);
INSERT INTO materials(id,material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES (2,'M-0002','工业路由器',24,'AVAILABLE',1,1,NOW()-INTERVAL 2 DAY);
INSERT INTO materials(id,material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES (3,'M-0003','无线接入点',0,'AVAILABLE',1,1,NOW()-INTERVAL 3 DAY);
INSERT INTO materials(id,material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES (4,'M-0004','条码扫描枪',61,'AVAILABLE',1,1,NOW()-INTERVAL 4 DAY);
INSERT INTO materials(id,material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES (5,'M-0005','温湿度传感器',320,'AVAILABLE',2,2,NOW()-INTERVAL 5 DAY);
INSERT INTO materials(id,material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES (6,'M-0006','继电器模块',165,'AVAILABLE',2,2,NOW()-INTERVAL 6 DAY);
INSERT INTO materials(id,material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES (7,'M-0007','电源适配器',72,'AVAILABLE',2,2,NOW()-INTERVAL 7 DAY);
INSERT INTO materials(id,material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES (8,'M-0008','光电开关',18,'AVAILABLE',2,2,NOW()-INTERVAL 8 DAY);
INSERT INTO materials(id,material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES (9,'M-0009','防静电手环',135,'AVAILABLE',3,2,NOW()-INTERVAL 9 DAY);
INSERT INTO materials(id,material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES (10,'M-0010','绝缘胶带',240,'AVAILABLE',3,2,NOW()-INTERVAL 10 DAY);
INSERT INTO materials(id,material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES (11,'M-0011','精密螺丝刀',42,'AVAILABLE',3,2,NOW()-INTERVAL 11 DAY);
INSERT INTO materials(id,material_number,name,quantity,status,material_type_id,warehouse_id,create_time)
    VALUES (12,'M-0012','标签打印纸',95,'AVAILABLE',3,2,NOW()-INTERVAL 12 DAY);
INSERT INTO material_applications(material_id,quantity,apply_reason,urgency,status,applicant_id,create_time)
VALUES (1,6,'实验室网络扩容','紧急','待审核',2,NOW()-INTERVAL 12 MINUTE),
(6,12,'生产线备件补充','普通','待审核',2,NOW()-INTERVAL 2 HOUR),
(9,5,'新员工工位配置','普通','待审核',2,NOW()-INTERVAL 1 DAY);
