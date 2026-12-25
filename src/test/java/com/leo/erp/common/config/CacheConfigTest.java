package com.leo.erp.common.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.cache.Cache;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisKeyCommands;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;

import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * CacheConfig 非阻塞 SCAN 清理策略回归测试：
 * 确认 Cache.clear() 走 BatchStrategies.scan(256)，绝不向 Redis 发送阻塞式 KEYS *。
 */
class CacheConfigTest {

    @Test
    void cacheClear_shouldUseIncrementalScan256InsteadOfBlockingKeys() {
        RedisConnectionFactory connectionFactory = mock(RedisConnectionFactory.class);
        RedisConnection connection = mock(RedisConnection.class);
        RedisKeyCommands keyCommands = mock(RedisKeyCommands.class);
        byte[] cachedKey = "leo:cache:v4:project-options::leo:project:all:7".getBytes(StandardCharsets.UTF_8);
        Cursor<byte[]> cursor = new ListCursor(List.of(cachedKey));

        when(connectionFactory.getConnection()).thenReturn(connection);
        when(connection.keyCommands()).thenReturn(keyCommands);
        when(connection.scan(any(ScanOptions.class))).thenReturn(cursor);

        CacheConfig config = new CacheConfig();
        RedisCacheManager cacheManager = config.cacheManager(
                connectionFactory, new ObjectMapper(), new RedisTuningProperties());
        cacheManager.afterPropertiesSet();

        Cache cache = cacheManager.getCache(CacheConfig.CACHE_PROJECT_OPTIONS);
        assertThat(cache).isNotNull();
        cache.clear();

        ArgumentCaptor<ScanOptions> scanCaptor = ArgumentCaptor.forClass(ScanOptions.class);
        verify(connection).scan(scanCaptor.capture());
        assertThat(scanCaptor.getValue().getCount()).isEqualTo(CacheConfig.CACHE_CLEAR_SCAN_BATCH_SIZE);
        verify(connection, never()).keys(any(byte[].class));
        verify(keyCommands, never()).keys(any(byte[].class));
        verify(connection).del(any(byte[][].class));
    }

    private static final class ListCursor implements Cursor<byte[]> {

        private final Iterator<byte[]> delegate;
        private boolean closed;
        private long position;

        private ListCursor(List<byte[]> items) {
            this.delegate = items.iterator();
        }

        @Override
        public long getCursorId() {
            return 0L;
        }

        @Override
        public CursorId getId() {
            return CursorId.of("0");
        }

        @Override
        public boolean isClosed() {
            return closed;
        }

        @Override
        public long getPosition() {
            return position;
        }

        @Override
        public void close() {
            closed = true;
        }

        @Override
        public boolean hasNext() {
            return !closed && delegate.hasNext();
        }

        @Override
        public byte[] next() {
            position++;
            return delegate.next();
        }
    }
}
