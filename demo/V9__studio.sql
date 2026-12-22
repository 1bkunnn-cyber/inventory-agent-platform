CREATE TABLE IF NOT EXISTS fm_definition (
 tenant_id BIGINT NOT NULL, category VARCHAR(16) NOT NULL, uid VARCHAR(64) NOT NULL,
 revision INT NOT NULL, payload MEDIUMTEXT NOT NULL, author BIGINT NOT NULL,
 PRIMARY KEY(tenant_id,category,uid,revision)
);
CREATE TABLE IF NOT EXISTS fm_execution (
 uid CHAR(36) PRIMARY KEY, tenant_id BIGINT NOT NULL, actor BIGINT NOT NULL,
 request_key VARCHAR(96) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 fingerprint CHAR(64) NOT NULL, payload MEDIUMTEXT NOT NULL, created_ms BIGINT NOT NULL,
 UNIQUE(tenant_id,actor,request_key), INDEX fm_recent(tenant_id,actor,created_ms)
);
