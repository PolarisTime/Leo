package com.leo.erp.market.schedule;

import com.leo.erp.common.schedule.ClusterScheduleLock;
import com.leo.erp.common.schedule.ScheduleJob;
import com.leo.erp.market.QuoteNotPublishedException;
import com.leo.erp.market.mysteel.MysteelProperties;
import com.leo.erp.market.service.SteelQuoteSyncService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Mysteel 行情定时抓取: 每日 10:35 / 13:05 / 16:35(Asia/Shanghai), 覆盖上午/中午/下午发布节奏。
 *
 * <p>每次调度均执行幂等的当日全时段 {@code syncAll(today)}：已入库文章跳过不重复抓取，
 * 若上午/中午因晚发或瞬时失败漏抓，后续定时轮次会自动补齐。</p>
 */
@Slf4j
@Component
public class SteelQuoteScheduledTasks {

    private final MysteelProperties properties;
    private final SteelQuoteSyncService steelQuoteSyncService;
    private final ClusterScheduleLock clusterScheduleLock;
    private final AtomicBoolean syncRunning = new AtomicBoolean(false);

    public SteelQuoteScheduledTasks(MysteelProperties properties,
                                    SteelQuoteSyncService steelQuoteSyncService,
                                    ClusterScheduleLock clusterScheduleLock) {
        this.properties = properties;
        this.steelQuoteSyncService = steelQuoteSyncService;
        this.clusterScheduleLock = clusterScheduleLock;
    }

    @Scheduled(cron = "${leo.market.steel-quote.sync.cron:0 35 10,13,16 * * *}",
            zone = "${leo.market.steel-quote.sync.zone:Asia/Shanghai}")
    public void syncSteelQuotes() {
        if (!properties.isEnabled() || !properties.getSync().isEnabled()) {
            return;
        }
        if (!syncRunning.compareAndSet(false, true)) {
            log.warn("跳过行情同步: 上一轮仍在执行");
            return;
        }
        try {
            // 跨实例互斥：拿到 PG 会话级咨询锁才执行，避免多实例/滚动发布期间重复抓取与重复写 market 表
            boolean executed = clusterScheduleLock.runIfLocked(ScheduleJob.STEEL_QUOTE_SYNC, () -> {
                try {
                    LocalDate today = LocalDate.now(ZoneId.of(properties.getSync().getZone()));
                    List<SteelQuoteSyncService.SyncResult> results = steelQuoteSyncService.syncAll(today);
                    long createdCount = results.stream().filter(SteelQuoteSyncService.SyncResult::created).count();
                    int totalRows = results.stream().mapToInt(SteelQuoteSyncService.SyncResult::rowCount).sum();
                    List<String> periods = results.stream()
                            .map(SteelQuoteSyncService.SyncResult::period).distinct().toList();
                    log.info("定时行情同步完成: {} {} (共 {} 篇, 新入库 {} 篇, {} 行)",
                            today, periods, results.size(), createdCount, totalRows);
                } catch (QuoteNotPublishedException ex) {
                    // 站点该日未发布(休市/节假日)属预期结果, 记为跳过而不是错误。
                    log.info("定时行情同步跳过: 该日无行情文章 - {}", ex.getMessage());
                } catch (Exception ex) {
                    // 定时任务兜底: 记录告警, 不让异常打穿调度线程
                    log.error("定时行情同步失败", ex);
                }
            });
            if (!executed) {
                log.info("跳过行情同步: 其它实例正在执行");
            }
        } catch (Exception ex) {
            log.error("定时行情同步失败: 获取集群锁异常", ex);
        } finally {
            syncRunning.set(false);
        }
    }
}
