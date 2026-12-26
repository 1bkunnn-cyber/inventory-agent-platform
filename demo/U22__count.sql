-- Stop writers. Run in a single MySQL session without --force.
-- Older releases cannot represent counts or adjustments. Never discard their history.
CREATE TEMPORARY TABLE count_downgrade_guard (incompatible BIGINT NOT NULL CHECK(incompatible=0));
INSERT INTO count_downgrade_guard
 SELECT (SELECT COUNT(*) FROM flow_stock_count)+(SELECT COUNT(*) FROM flow_adjustment);
DROP TABLE flow_adjustment, flow_stock_count;
DROP TEMPORARY TABLE count_downgrade_guard;
