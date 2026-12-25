package com.leo.erp.market.mysteel;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MysteelRateLimiterTest {

    @Test
    void interval为0时立即返回() {
        MysteelProperties properties = mock(MysteelProperties.class);
        when(properties.getRateLimitMillis()).thenReturn(0L);
        MysteelRateLimiter limiter = new MysteelRateLimiter(properties);

        long start = System.currentTimeMillis();
        limiter.acquire();
        assertThat(System.currentTimeMillis() - start).isLessThan(50);
    }

    @Test
    void 首次请求不无条件休眠且连续请求按剩余间隔节流() {
        MysteelProperties properties = mock(MysteelProperties.class);
        when(properties.getRateLimitMillis()).thenReturn(50L);
        MysteelRateLimiter limiter = new MysteelRateLimiter(properties);

        long firstStart = System.currentTimeMillis();
        limiter.acquire();
        assertThat(System.currentTimeMillis() - firstStart).isLessThan(35);

        long secondStart = System.currentTimeMillis();
        limiter.acquire();
        assertThat(System.currentTimeMillis() - secondStart).isGreaterThanOrEqualTo(30);
    }

    @Test
    void 超过配置间隔后的后续请求不再休眠() {
        long[] clock = {1_000_000_000L};
        MysteelRateLimiter limiter = new MysteelRateLimiter(1000L, () -> clock[0]);

        limiter.acquire();
        // 模拟前一次 HTTP 请求耗时已超过 1000ms
        clock[0] += 1_200_000_000L;

        long start = System.currentTimeMillis();
        limiter.acquire();
        assertThat(System.currentTimeMillis() - start).isLessThan(50);
    }
}
