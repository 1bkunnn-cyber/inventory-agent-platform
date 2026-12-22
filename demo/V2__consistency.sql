-- MySQL 8. Apply once after checking duplicates and invalid quantities.
ALTER TABLE stock_outs ADD UNIQUE KEY uk_application(application_id),
 ADD UNIQUE KEY uk_outbound(outbound_number), ADD CHECK(quantity > 0);
ALTER TABLE stock_ins ADD CHECK(quantity > 0);
ALTER TABLE materials ADD CHECK(quantity >= 0);
ALTER TABLE material_applications ADD CHECK(quantity > 0),
 ADD INDEX ix_application_status_time(status, create_time, id);
ALTER TABLE employees ADD UNIQUE KEY uk_bound_user(user_id);
ALTER TABLE vehicles ADD current_transportation_id BIGINT NULL;
ALTER TABLE transportations ADD completed BIT NOT NULL DEFAULT 0;
CREATE TABLE stock_movement (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, material_id BIGINT NOT NULL,
 warehouse_id BIGINT NOT NULL, source_type VARCHAR(16) NOT NULL,
 source_id BIGINT NOT NULL, delta INT NOT NULL, actor_id BIGINT NOT NULL,
 created_at DATETIME(6) NOT NULL, UNIQUE KEY uk_source(source_type,source_id),
 INDEX ix_history(material_id,id), CHECK(delta <> 0)
);
CREATE TABLE opening_balance (material_id BIGINT PRIMARY KEY, quantity INT NOT NULL);
INSERT INTO opening_balance SELECT id,quantity FROM materials;
CREATE VIEW stock_reconciliation AS
 SELECT m.id,m.name,m.quantity AS actual,COALESCE(b.quantity,0)+COALESCE(s.qty,0) AS expected
 FROM materials m LEFT JOIN opening_balance b ON b.material_id=m.id
 LEFT JOIN (SELECT material_id,SUM(delta) qty FROM stock_movement GROUP BY material_id) s ON s.material_id=m.id;
