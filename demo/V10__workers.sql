CREATE TABLE IF NOT EXISTS fm_worker_job (
 uid CHAR(36) PRIMARY KEY,
 input_json MEDIUMTEXT NOT NULL,
 checkpoint_json MEDIUMTEXT NOT NULL,
 owner_id CHAR(36),
 epoch BIGINT NOT NULL DEFAULT 0,
 ready_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 INDEX fm_ready(ready_at,uid)
);
