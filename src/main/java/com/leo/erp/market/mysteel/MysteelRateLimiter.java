package com.leo.erp.market.mysteel;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * 请求节流: 相邻 Mysteel 请求间隔, 降低触发站点风控概率。
 */
@Component
public class MysteelRateLimiter {

    private final long intervalNanos;
    private final LongSupplier nanoClock;
    private final Object lock = new Object();
    private boolean hasAcquired;
    private long nextAllowedNanos;

    @Autowired
    public MysteelRateLimiter(MysteelProperties properties) {
        this(properties.getRateLimitMillis(), System::nanoTime);
    }

    MysteelRateLimiter(long intervalMillis, LongSupplier nanoClock) {
        this.intervalNanos = intervalMillis <= 0 ? 0L : TimeUnit.MILLISECONDS.toNanos(intervalMillis);
        this.nanoClock = nanoClock;
    }

    /** 获取一次请求许可(仅按距上次请求的剩余间隔休眠, 首次与已超间隔时无需等待)。 */
    public void acquire() {
        if (intervalNanos <= 0) {
            return;
        }
        long waitNanos;
        synchronized (lock) {
            long now = nanoClock.getAsLong();
            if (!hasAcquired) {
                hasAcquired = true;
                nextAllowedNanos = now + intervalNanos;
                return;
            }
            waitNanos = nextAllowedNanos - now;
            long scheduledAt = waitNanos > 0 ? nextAllowedNanos : now;
            nextAllowedNanos = scheduledAt + intervalNanos;
        }
        if (waitNanos <= 0) {
            return;
        }
        sleepNanos(waitNanos);
    }

    private void sleepNanos(long waitNanos) {
        long millis = waitNanos / 1_000_000L;
        int nanos = (int) (waitNanos % 1_000_000L);
        try {
            Thread.sleep(millis, nanos);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "行情同步被中断");
        }
    }
}
