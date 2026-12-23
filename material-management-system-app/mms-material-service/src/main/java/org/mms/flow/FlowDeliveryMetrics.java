package org.mms.flow;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class FlowDeliveryMetrics {
    private record Snapshot(long failed, long overdue, long sampledAt) {}
    private volatile Snapshot latest = new Snapshot(0, 0, 0);
    private final JdbcTemplate db;

    public FlowDeliveryMetrics(JdbcTemplate db, MeterRegistry meters) {
        this.db = db;
        meters.gauge("flowmind.delivery.failed", this, m -> m.latest.failed());
        meters.gauge("flowmind.delivery.overdue", this, m -> m.latest.overdue());
        meters.gauge("flowmind.delivery.sample.timestamp.seconds", this, m -> m.latest.sampledAt());
    }

    // Each replica observes the same outbox. Use the status,nextAt index and keep SQL off the scrape path.
    @Scheduled(fixedDelay = 15000)
    void sample() {
        latest = db.queryForObject("""
            SELECT (SELECT COUNT(*) FROM flow_event WHERE status='FAILED'),
                   (SELECT COUNT(*) FROM flow_event WHERE status='PENDING'
                      AND nextAt < TIMESTAMPADD(SECOND,-60,CURRENT_TIMESTAMP))
            """, (rs, row) -> new Snapshot(rs.getLong(1), rs.getLong(2), Instant.now().getEpochSecond()));
    }
}
