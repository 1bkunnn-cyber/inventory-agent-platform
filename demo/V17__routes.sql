CREATE TABLE IF NOT EXISTS fm_mcp_route_access (
 tenant_id BIGINT NOT NULL,
 service VARCHAR(48) NOT NULL,
 enabled TINYINT NOT NULL DEFAULT 0,
 revision BIGINT NOT NULL DEFAULT 1,
 failures INT NOT NULL DEFAULT 0,
 open_until BIGINT NOT NULL DEFAULT 0,
 PRIMARY KEY (tenant_id,service)
) DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS fm_mcp_route_audit (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 tenant_id BIGINT NOT NULL,
 service VARCHAR(48) NOT NULL,
 actor BIGINT NOT NULL,
 operation VARCHAR(16) NOT NULL,
 outcome VARCHAR(32) NOT NULL,
 created_ms BIGINT NOT NULL,
 INDEX ix_route_audit (tenant_id,id)
) DEFAULT CHARSET=utf8mb4;

INSERT IGNORE INTO fm_mcp_route_access (tenant_id,service,enabled,revision,failures,open_until)
 SELECT tenant_id,'carrier',enabled,revision,failures,open_until FROM fm_mcp_access;
INSERT IGNORE INTO fm_mcp_route_audit (id,tenant_id,service,actor,operation,outcome,created_ms)
 SELECT id,tenant_id,'carrier',actor,operation,outcome,created_ms FROM fm_mcp_audit;
