-- InventoryBoundary reserves tenant 1 for the historical warehouse.
ALTER TABLE flow_tenant AUTO_INCREMENT=1000;
CREATE TABLE flow_trial_install (id TINYINT PRIMARY KEY);
INSERT INTO flow_trial_install VALUES (1);
