package org.mms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mms.pojo.dto.DepartmentDto;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DepartmentCacheTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final DepartmentCache cache = new DepartmentCache(redis, new ObjectMapper(), metrics);

    @Test
    void hitDoesNotCallDatabaseAndEvictionDeletesGeneration() {
        ValueOperations<String,String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(DepartmentCache.DATA)).thenReturn("[{\"id\":2,\"name\":\"IT\"}]");
        assertEquals("IT", cache.read(() -> fail("cache miss")).get(0).getName());
        assertEquals(1, metrics.get("mms.cache.requests").tag("result", "hit").counter().count());
        cache.invalidate();
        verify(redis).delete(List.of(DepartmentCache.GENERATION, DepartmentCache.DATA));
    }

    @Test
    void failureFallsBackAndDoesNotUndoCommittedWrite() {
        when(redis.opsForValue()).thenThrow(new IllegalStateException());
        when(redis.delete(anyCollection())).thenThrow(new IllegalStateException());
        var rows = List.of(new DepartmentDto());
        assertSame(rows, cache.read(() -> rows));
        assertDoesNotThrow(cache::invalidate);
        assertEquals(1, metrics.get("mms.cache.requests").tag("result","fallback").counter().count());
        assertEquals(1, metrics.get("mms.cache.invalidation.errors").counter().count());
    }

    @Test
    void largeResultIsNotCached() {
        ValueOperations<String,String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(DepartmentCache.GENERATION)).thenReturn("v1");
        var rows = java.util.Collections.nCopies(201, new DepartmentDto());
        assertSame(rows, cache.read(() -> rows));
        verify(redis, never()).execute(any(org.springframework.data.redis.core.script.RedisScript.class),
                anyList(), any(Object[].class));
    }
}
