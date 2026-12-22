CREATE TABLE IF NOT EXISTS ai_runs (
  id CHAR(36) PRIMARY KEY,
  actor_id BIGINT NOT NULL,
  manager_scope BOOLEAN NOT NULL,
  conversation_id CHAR(36) NOT NULL,
  version INT NOT NULL,
  state VARCHAR(32) NOT NULL,
  snapshot MEDIUMTEXT NOT NULL,
  context_json TEXT NOT NULL,
  created_ms BIGINT NOT NULL,
  touched_ms BIGINT NOT NULL,
  INDEX ai_history(actor_id,manager_scope,created_ms),
  INDEX ai_context(actor_id,conversation_id,created_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
