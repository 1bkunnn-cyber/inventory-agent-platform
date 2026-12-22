package org.mms.events;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mms.security.CurrentUser;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StockEventPumpTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final StockDeliveries deliveries = mock(StockDeliveries.class);
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final StockEventPump pump = new StockEventPump(deliveries, redis, metrics);

    @Test
    void duplicateReceiptSkipsAlertInsert() {
        var db = mock(JdbcTemplate.class);
        when(db.update(contains("UPDATE stock_delivery"), eq(9L))).thenReturn(1, 0);
        var store = new StockDeliveries(db, mock(CurrentUser.class));
        assertTrue(store.consume(9));
        assertFalse(store.consume(9));
        verify(db, times(1)).update(contains("INSERT INTO stock_alert"), eq(9L));
    }

    @Test
    void failureDoesNotAckAndPendingEntryIsRetried() {
        ListOperations<String,String> queue = mock(ListOperations.class);
        when(redis.opsForList()).thenReturn(queue);
        when(queue.rightPopAndLeftPush(StockEventPump.READY, StockEventPump.PROCESSING))
                .thenReturn("5", (String)null);
        when(deliveries.consume(5)).thenThrow(new IllegalStateException()).thenReturn(true);
        pump.consume();
        verify(queue,never()).remove(anyString(), anyLong(), any());
        when(queue.index(StockEventPump.PROCESSING, -1)).thenReturn("5");
        pump.consume();
        verify(queue).remove(StockEventPump.PROCESSING, 1, "5");
        assertEquals(1, metrics.get("mms.events").tag("result","consumed").counter().count());
        assertEquals(1, metrics.get("mms.events").tag("result","error").counter().count());
    }

    @Test
    void retryRequiresSuccessfulLease() {
        var retry = new StockDeliveries.Delivery(5, 1);
        when(deliveries.due()).thenReturn(List.of(retry));
        when(deliveries.claim(retry)).thenReturn(false, true);
        pump.publish();
        verifyNoInteractions(redis);
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class),
                anyList(), eq("5"))).thenReturn(1L);
        pump.publish();
        assertEquals(1, metrics.get("mms.events").tag("result","retry").counter().count());
    }
}
