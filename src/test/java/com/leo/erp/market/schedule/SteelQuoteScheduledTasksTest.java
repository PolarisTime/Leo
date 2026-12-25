package com.leo.erp.market.schedule;

import com.leo.erp.common.schedule.ClusterScheduleLock;
import com.leo.erp.common.schedule.ScheduleJob;
import com.leo.erp.market.QuoteNotPublishedException;
import com.leo.erp.market.mysteel.MysteelProperties;
import com.leo.erp.market.service.SteelQuoteSyncService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SteelQuoteScheduledTasksTest {

    @Mock
    private SteelQuoteSyncService syncService;

    @Mock
    private ClusterScheduleLock clusterScheduleLock;

    @Test
    void syncSteelQuotes_callsSyncAllForTodaySoMissedSlotsSelfHeal() {
        MysteelProperties properties = new MysteelProperties();
        SteelQuoteScheduledTasks tasks = new SteelQuoteScheduledTasks(properties, syncService, clusterScheduleLock);
        LocalDate today = LocalDate.now(ZoneId.of(properties.getSync().getZone()));
        when(clusterScheduleLock.runIfLocked(eq(ScheduleJob.STEEL_QUOTE_SYNC), any())).thenAnswer(inv -> {
            Runnable runnable = inv.getArgument(1);
            runnable.run();
            return true;
        });
        when(syncService.syncAll(today)).thenReturn(List.of(
                new SteelQuoteSyncService.SyncResult(1L, "https://jiancai.mysteel.com/m/1.html",
                        today.toString(), "0940", "上午", 540, true),
                new SteelQuoteSyncService.SyncResult(2L, "https://jiancai.mysteel.com/m/2.html",
                        today.toString(), "1150", "中午", 540, false)));

        tasks.syncSteelQuotes();

        verify(syncService).syncAll(today);
    }

    @Test
    void syncSteelQuotes_swallowsClosedDayWithoutPropagating() {
        MysteelProperties properties = new MysteelProperties();
        SteelQuoteScheduledTasks tasks = new SteelQuoteScheduledTasks(properties, syncService, clusterScheduleLock);
        when(clusterScheduleLock.runIfLocked(eq(ScheduleJob.STEEL_QUOTE_SYNC), any())).thenAnswer(inv -> {
            Runnable runnable = inv.getArgument(1);
            runnable.run();
            return true;
        });
        when(syncService.syncAll(any(LocalDate.class))).thenThrow(new QuoteNotPublishedException("休市"));

        assertThatCode(tasks::syncSteelQuotes).doesNotThrowAnyException();
    }
}
