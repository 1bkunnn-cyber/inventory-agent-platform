-- A count captures both ledger cursors. Adjustments never contribute to document fulfilment.
CREATE TABLE IF NOT EXISTS flow_stock_count (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 tenantId BIGINT NOT NULL, resourceId BIGINT NOT NULL, counterId BIGINT NOT NULL,
 requestId VARCHAR(100) COLLATE utf8mb4_bin NOT NULL,
 bookTotal BIGINT NOT NULL, bookReserved BIGINT NOT NULL,
 postingId BIGINT NOT NULL, adjustmentId BIGINT NOT NULL,
 counted BIGINT, note VARCHAR(300), status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
 reviewerId BIGINT, createdAt DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6), reviewedAt DATETIME(6),
 UNIQUE(tenantId,resourceId,counterId,requestId), INDEX ix_count_resource(tenantId,resourceId,id),
 CHECK(bookTotal>=bookReserved AND bookReserved>=0),
 CHECK(counted IS NULL OR counted>=0),
 CHECK(status IN ('OPEN','PENDING','STALE','APPROVED','REJECTED')),
 CHECK(status<>'APPROVED' OR (counted IS NOT NULL AND counted>=bookReserved
     AND reviewerId IS NOT NULL AND reviewerId<>counterId AND reviewedAt IS NOT NULL))
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS flow_adjustment (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 tenantId BIGINT NOT NULL, resourceId BIGINT NOT NULL, countId BIGINT NOT NULL UNIQUE,
 delta BIGINT NOT NULL, postedAt DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
 INDEX ix_adjustment_resource(tenantId,resourceId,id),
 FOREIGN KEY(countId) REFERENCES flow_stock_count(id),
 CHECK(delta<>0)
) ENGINE=InnoDB;
