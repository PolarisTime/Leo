package com.leo.erp.master.service;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * ReferenceSnapshotSyncService 级联快照同步回归测试：
 * 验证所有快照 UPDATE 携带 IS DISTINCT FROM 守卫，且项目改名覆盖 so_sales_return 与 mk_quote_sheet。
 */
class ReferenceSnapshotSyncServiceTest {

    @Test
    void syncProjectName_shouldIncludeSalesReturnAndQuoteSheetAndGuardWithIsDistinctFrom() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ReferenceSnapshotSyncService service = new ReferenceSnapshotSyncService(jdbc);

        service.syncProjectName(88L, "新项目名");

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc, atLeastOnce()).update(sqlCaptor.capture(), eq("新项目名"), eq(88L), eq("新项目名"));

        List<String> sqls = sqlCaptor.getAllValues();
        assertThat(sqls)
                .anyMatch(sql -> sql.contains("UPDATE so_sales_return SET project_name = ?"))
                .anyMatch(sql -> sql.contains("UPDATE mk_quote_sheet SET project_name = ?"))
                .allSatisfy(sql -> assertThat(sql)
                        .contains("WHERE project_id = ? AND project_name IS DISTINCT FROM ?"));
    }

    @Test
    void syncCustomerName_shouldGuardAllTablesWithIsDistinctFrom() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ReferenceSnapshotSyncService service = new ReferenceSnapshotSyncService(jdbc);

        service.syncCustomerName(12L, "新客户");

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbc, atLeastOnce()).update(sqlCaptor.capture(), eq("新客户"), eq(12L), eq("新客户"));
        assertThat(sqlCaptor.getAllValues())
                .allSatisfy(sql -> assertThat(sql)
                        .contains("WHERE customer_id = ? AND customer_name IS DISTINCT FROM ?"));
    }

    @Test
    void syncProjectName_shouldSkipBlankOrNullInputs() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ReferenceSnapshotSyncService service = new ReferenceSnapshotSyncService(jdbc);

        service.syncProjectName(null, "新项目名");
        service.syncProjectName(88L, "   ");

        verifyNoInteractions(jdbc);
        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(), any());
    }
}
