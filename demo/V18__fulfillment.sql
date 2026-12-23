-- Stop writers before upgrading. Keep the V11 ledger intact for downgrade.
CREATE TABLE IF NOT EXISTS flow_posting (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 tenantId BIGINT NOT NULL, resourceId BIGINT NOT NULL, documentId BIGINT NOT NULL,
 version INT NOT NULL, actorId BIGINT NOT NULL, delta BIGINT NOT NULL,
 postedAt DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 UNIQUE(tenantId,documentId,version), INDEX ix_posting_resource(tenantId,resourceId,id),
 CHECK(delta<>0)
) ENGINE=InnoDB;

INSERT INTO flow_posting(tenantId,resourceId,documentId,version,actorId,delta,postedAt)
 SELECT m.tenantId,m.resourceId,m.documentId,d.version,m.actorId,m.delta,m.postedAt
 FROM flow_movement m JOIN flow_doc d ON d.id=m.documentId AND d.tenantId=m.tenantId
 LEFT JOIN flow_posting p ON p.tenantId=m.tenantId AND p.documentId=m.documentId
 WHERE p.id IS NULL
 ORDER BY m.postedAt,m.documentId;
