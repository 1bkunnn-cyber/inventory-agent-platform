-- MySQL 8. Safe to reapply after V2. Rows are receipts as well as delivery leases.
CREATE TABLE IF NOT EXISTS stock_delivery (
    movement_id BIGINT PRIMARY KEY,
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    consumed_at DATETIME(6) NULL,
    KEY ix_delivery_due (consumed_at, next_attempt_at, movement_id)
);
CREATE TABLE IF NOT EXISTS stock_alert (
    movement_id BIGINT PRIMARY KEY,
    material_id BIGINT NOT NULL,
    material_name VARCHAR(255) NOT NULL,
    quantity INT NOT NULL,
    threshold_value INT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    KEY ix_alert_recent (created_at, movement_id)
);
