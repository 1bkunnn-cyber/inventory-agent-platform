CREATE TABLE IF NOT EXISTS fm_agent_profile (
 tenant_id BIGINT NOT NULL, agent_role VARCHAR(32) NOT NULL,
 revision INT NOT NULL, prompt VARCHAR(800) NOT NULL,
 actor BIGINT NOT NULL, created_ms BIGINT NOT NULL,
 PRIMARY KEY(tenant_id,agent_role,revision)
) DEFAULT CHARSET=utf8mb4;
