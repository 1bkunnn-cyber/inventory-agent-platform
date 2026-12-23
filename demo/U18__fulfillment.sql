-- Stop writers. Run in one MySQL session without --force. V17 cannot represent partial
-- issues. Refuse downgrade if any exist, including cancelled or fully issued split orders.
CREATE TEMPORARY TABLE downgrade_guard (incompatible BIGINT NOT NULL CHECK(incompatible=0));
INSERT INTO downgrade_guard
 SELECT COUNT(*) FROM flow_posting p LEFT JOIN flow_doc d
 ON d.tenantId=p.tenantId AND d.id=p.documentId AND d.resourceId=p.resourceId
 WHERE d.id IS NULL OR d.status<>'COMPLETED' OR d.version<>p.version
 OR p.delta<>CASE WHEN d.type='STOCK' THEN -d.quantity ELSE d.quantity END;
INSERT INTO flow_movement(tenantId,resourceId,documentId,actorId,delta,postedAt)
 SELECT p.tenantId,p.resourceId,p.documentId,p.actorId,p.delta,p.postedAt FROM flow_posting p
 LEFT JOIN flow_movement m ON m.tenantId=p.tenantId AND m.documentId=p.documentId
 WHERE m.documentId IS NULL;
DROP TABLE flow_posting;
DROP TEMPORARY TABLE downgrade_guard;
