package org.mms.flow;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FlowDeliveryMetricsTest {
    @Test void countsOnlyExpiredRetriesAndFailedEventsAndRetainsLastGoodSample() {
        var db = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
            + ";MODE=MySQL;DB_CLOSE_DELAY=-1"));
        var meters = new SimpleMeterRegistry();
        try {
            var sampler = new FlowDeliveryMetrics(db, meters);
            var failed = meters.get("flowmind.delivery.failed").gauge();
            var overdue = meters.get("flowmind.delivery.overdue").gauge();
            var sampledAt = meters.get("flowmind.delivery.sample.timestamp.seconds").gauge();
            assertEquals(0, sampledAt.value());
            db.execute("create table flow_event(status varchar(16), nextAt timestamp)");
            db.execute("""
                insert into flow_event values
                ('FAILED','2000-01-01'),('FAILED','2099-01-01'),('SENT','2000-01-01'),
                ('PENDING','2000-01-01'),('PENDING',current_timestamp),('PENDING','2099-01-01')
                """);
            sampler.sample();
            assertEquals(2, failed.value());
            assertEquals(1, overdue.value());
            double last = sampledAt.value();
            assertTrue(last > 0);
            db.execute("alter table flow_event rename to unavailable");
            assertThrows(DataAccessException.class, sampler::sample);
            assertEquals(last, sampledAt.value());
            assertEquals(2, failed.value());
            assertEquals(1, overdue.value());
            db.execute("alter table unavailable rename to flow_event");
            db.update("update flow_event set status='SENT'");
            sampler.sample();
            assertEquals(0, failed.value());
            assertEquals(0, overdue.value());
        } finally {
            meters.close();
        }
    }
}
