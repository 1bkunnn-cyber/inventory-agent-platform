CREATE TABLE IF NOT EXISTS flow_grant_epoch (
 tenantId BIGINT NOT NULL, userId BIGINT NOT NULL, revision BIGINT NOT NULL,
 PRIMARY KEY(tenantId,userId)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS flow_registration_invite (
 digest CHAR(64) PRIMARY KEY, expiresAt DATETIME NOT NULL,
 consumedBy BIGINT UNIQUE, consumedAt DATETIME, revokedAt DATETIME,
 INDEX ix_invite_expiry(expiresAt)
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS flow_member_audit (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, tenantId BIGINT NOT NULL, actorId BIGINT NOT NULL,
 userId BIGINT NOT NULL, action VARCHAR(16) NOT NULL, previousRole VARCHAR(16),
 previousOrg VARCHAR(100), newRole VARCHAR(16), newOrg VARCHAR(100),
 createdAt DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6), INDEX ix_member_history(tenantId,id)
) ENGINE=InnoDB;
