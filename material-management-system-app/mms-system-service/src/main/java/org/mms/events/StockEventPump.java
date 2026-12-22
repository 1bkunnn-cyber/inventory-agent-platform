package org.mms.events;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@ConditionalOnProperty(name = "mms.events.enabled", havingValue = "true")
public class StockEventPump {
    private static final Logger log = LoggerFactory.getLogger(StockEventPump.class);
    static final String READY = "mms:stock:v1:ready";
    static final String PROCESSING = "mms:stock:v1:processing";
    private static final DefaultRedisScript<Long> OFFER = new DefaultRedisScript<>("""
            if redis.call('LLEN', KEYS[1]) >= 2048 then return 0 end
            redis.call('LREM', KEYS[2], 0, ARGV[1])
            redis.call('LPUSH', KEYS[1], ARGV[1])
            return 1
            """, Long.class);

    private final StockDeliveries deliveries;
    private final StringRedisTemplate redis;
    private final MeterRegistry meters;

    public StockEventPump(StockDeliveries deliveries, StringRedisTemplate redis, MeterRegistry meters) {
        this.deliveries = deliveries;
        this.redis = redis;
        this.meters = meters;
    }

    @Scheduled(fixedDelayString = "${mms.events.publish-ms:2000}")
    public void publish() {
        try {
            for (var item : deliveries.due()) {
                if (!deliveries.claim(item)) continue;
                Long added = redis.execute(OFFER, List.of(READY, PROCESSING), Long.toString(item.id()));
                if (!Long.valueOf(1).equals(added)) {
                    count("error");
                    break;
                }
                count(item.attempts() == 0 ? "published" : "retry");
            }
        } catch (RuntimeException failure) {
            failed("publish", failure);
        }
    }

    @Scheduled(fixedDelayString = "${mms.events.consume-ms:1000}")
    public void consume() {
        try {
            var queue = redis.opsForList();
            for (int i = 0; i < 64; i++) {
                String message = queue.rightPopAndLeftPush(READY, PROCESSING);
                if (message == null) break;
                handle(message);
            }
            // Recover a lost ACK, including a crash just after the database commit.
            String pending = queue.index(PROCESSING, -1);
            if (pending != null) handle(pending);
        } catch (RuntimeException failure) {
            failed("consume", failure);
        }
    }

    private void handle(String message) {
        if (!message.matches("[1-9][0-9]{0,18}") ||
                (message.length() == 19 && message.compareTo("9223372036854775807") > 0)) {
            count("error");
        } else {
            count(deliveries.consume(Long.parseLong(message)) ? "consumed" : "duplicate");
        }
        redis.opsForList().remove(PROCESSING, 1, message);
    }

    private void failed(String phase, RuntimeException failure) {
        count("error");
        log.warn("Stock event {} failed, pending receipts retained: {}", phase, failure.getClass().getSimpleName());
    }

    private void count(String result) {
        meters.counter("mms.events", "result", result).increment();
    }
}
