CREATE TABLE IF NOT EXISTS fm_model_budget (
 actor BIGINT PRIMARY KEY, minute_id BIGINT NOT NULL, spent INT NOT NULL
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS flow_balance (
 tenantId BIGINT NOT NULL, resourceId BIGINT NOT NULL, opening BIGINT NOT NULL,
 PRIMARY KEY(tenantId,resourceId)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS flow_movement (
 tenantId BIGINT NOT NULL, resourceId BIGINT NOT NULL, documentId BIGINT NOT NULL,
 actorId BIGINT NOT NULL, delta BIGINT NOT NULL, postedAt DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 PRIMARY KEY(tenantId,documentId), INDEX ix_resource(tenantId,resourceId,postedAt,documentId),
 CHECK(delta<>0)
) ENGINE=InnoDB;

-- Backfill posted orders once. Repeated migration never changes captured opening balances.
INSERT IGNORE INTO flow_movement(tenantId,resourceId,documentId,actorId,delta,postedAt)
 SELECT d.tenantId,d.resourceId,d.id,a.actorId,CASE WHEN d.type='STOCK' THEN -d.quantity ELSE d.quantity END,a.createdAt
 FROM flow_doc d JOIN flow_audit a ON a.documentId=d.id AND a.tenantId=d.tenantId AND a.action='COMPLETE'
 WHERE d.status='COMPLETED' AND d.type IN ('STOCK','PURCHASE');

INSERT IGNORE INTO flow_balance(tenantId,resourceId,opening)
 SELECT r.tenantId,r.id,r.total-COALESCE(sum(m.delta),0)
 FROM flow_resource r LEFT JOIN flow_movement m ON r.tenantId=m.tenantId AND r.id=m.resourceId
 WHERE r.kind='STOCK' GROUP BY r.tenantId,r.id,r.total;
