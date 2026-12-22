CREATE TABLE IF NOT EXISTS fm_plan (
 tenant_id BIGINT NOT NULL, actor BIGINT NOT NULL,
 request_key VARCHAR(96) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 scope_hash CHAR(64) NOT NULL, fingerprint CHAR(64) NOT NULL,
 payload MEDIUMTEXT, created_ms BIGINT NOT NULL, lease_ms BIGINT NOT NULL, owner_id CHAR(36) NOT NULL,
 PRIMARY KEY(tenant_id,actor,request_key), INDEX fm_plan_recent(tenant_id,actor,scope_hash,created_ms)
);
