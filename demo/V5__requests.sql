CREATE TABLE IF NOT EXISTS application_requests (
    actor_id BIGINT NOT NULL,
    request_key VARBINARY(128) NOT NULL,
    request_hash VARBINARY(32) NOT NULL,
    application_id BIGINT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (actor_id, request_key)
);
