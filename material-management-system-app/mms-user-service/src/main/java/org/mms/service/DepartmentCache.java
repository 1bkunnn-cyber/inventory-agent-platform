package org.mms.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.mms.pojo.dto.DepartmentDto;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Component
public class DepartmentCache {
    static final String DATA = "mms:departments:v1:data";
    static final String GENERATION = "mms:departments:v1:generation";
    // A concurrent write invalidates the reader's generation before it can repopulate stale data.
    private static final DefaultRedisScript<Long> FILL = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                redis.call('SETEX', KEYS[2], 60, ARGV[2])
                return 1
            end
            return 0
            """, Long.class);
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final MeterRegistry meters;

    public DepartmentCache(StringRedisTemplate redis, ObjectMapper json, MeterRegistry meters) {
        this.redis = redis;
        this.json = json;
        this.meters = meters;
    }

    public List<DepartmentDto> read(Supplier<List<DepartmentDto>> loader) {
        String generation;
        try {
            var values = redis.opsForValue();
            String data = values.get(DATA);
            if (data != null) {
                var rows = Arrays.asList(json.readValue(data, DepartmentDto[].class));
                count("hit");
                return rows;
            }
            values.setIfAbsent(GENERATION, UUID.randomUUID().toString(), Duration.ofMinutes(5));
            generation = values.get(GENERATION);
        } catch (RuntimeException | JsonProcessingException unavailable) {
            count("fallback");
            return loader.get();
        }

        List<DepartmentDto> rows = loader.get();
        try {
            if (generation != null && rows.size() <= 200) {
                redis.execute(FILL, List.of(GENERATION, DATA), generation, json.writeValueAsString(rows));
            }
            count("miss");
        } catch (RuntimeException | JsonProcessingException unavailable) {
            count("fallback");
        }
        return rows;
    }

    public void invalidate() {
        try {
            redis.delete(List.of(GENERATION, DATA));
        } catch (RuntimeException unavailable) {
            meters.counter("mms.cache.invalidation.errors").increment();
        }
    }

    private void count(String result) {
        meters.counter("mms.cache.requests", "result", result).increment();
    }
}
