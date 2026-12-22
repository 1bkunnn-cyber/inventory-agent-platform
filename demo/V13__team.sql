CREATE TABLE IF NOT EXISTS fm_team (
 uid CHAR(36) PRIMARY KEY, tenant_id BIGINT NOT NULL, actor BIGINT NOT NULL,
 request_key VARCHAR(96) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 visibility VARCHAR(512) NOT NULL, input_json TEXT NOT NULL,
 status VARCHAR(32) NOT NULL, created_ms BIGINT NOT NULL, deadline DATETIME(6) NOT NULL,
 tokens BIGINT NOT NULL DEFAULT 0, replans INT NOT NULL DEFAULT 0,
 draft_json TEXT, order_id BIGINT,
 UNIQUE(tenant_id,actor,request_key), INDEX team_history(tenant_id,actor,created_ms),
 INDEX team_active(status,deadline)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS fm_team_task (
 team_id CHAR(36) NOT NULL, node_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 position_no INT NOT NULL, node_json TEXT NOT NULL, status VARCHAR(24) NOT NULL,
 ready_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 owner_id CHAR(36), epoch INT NOT NULL DEFAULT 0, result_json MEDIUMTEXT, failure VARCHAR(64),
 PRIMARY KEY(team_id,node_id), INDEX team_ready(team_id,status,ready_at),
 FOREIGN KEY(team_id) REFERENCES fm_team(uid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS fm_team_message (
 seq BIGINT AUTO_INCREMENT PRIMARY KEY, team_id CHAR(36) NOT NULL,
 sender VARCHAR(64) NOT NULL, recipient VARCHAR(64) NOT NULL, kind VARCHAR(32) NOT NULL,
 body TEXT NOT NULL, created_ms BIGINT NOT NULL, INDEX team_messages(team_id,seq),
 FOREIGN KEY(team_id) REFERENCES fm_team(uid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
