package com.leo.erp.market.web;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.market.service.SteelArticleQueryService;
import com.leo.erp.market.service.SteelQuoteSyncService;
import com.leo.erp.market.service.SteelxQuoteSyncService;
import com.leo.erp.market.web.dto.SteelQuoteSyncRequest;
import com.leo.erp.market.web.dto.SteelQuoteSyncResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SteelQuoteSyncControllerTest {

    @Mock
    private SteelQuoteSyncService syncService;

    @Mock
    private SteelxQuoteSyncService steelxSyncService;

    @Mock
    private SteelArticleQueryService articleQueryService;

    @Test
    void create_withArticleUrl_importsSingleMysteelArticle() {
        SteelQuoteSyncController controller = new SteelQuoteSyncController(
                syncService, steelxSyncService, articleQueryService, "Asia/Shanghai");
        String url = "https://jiancai.mysteel.com/m/26121809/B0F16B99446FE5D5.html";
        when(syncService.syncByUrl(url)).thenReturn(new SteelQuoteSyncService.SyncResult(
                100L, url, "2026-12-18", "0940", "上午", 544, true));

        ResponseEntity<SteelQuoteSyncResponse> response = controller.create(
                new SteelQuoteSyncRequest(null, List.of(), "MYSTEEL", null, url));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().articleUrl()).isEqualTo(url);
        assertThat(response.getBody().period()).isEqualTo("上午");
        assertThat(response.getBody().periods()).containsExactly("上午");
        assertThat(response.getBody().rowCount()).isEqualTo(544);
        verify(syncService).syncByUrl(url);
    }

    @Test
    void create_withArticleUrlAndSteelxSource_rejectsValidationError() {
        SteelQuoteSyncController controller = new SteelQuoteSyncController(
                syncService, steelxSyncService, articleQueryService, "Asia/Shanghai");

        assertThatThrownBy(() -> controller.create(new SteelQuoteSyncRequest(
                null, List.of(), "STEELX", null, "https://jiancai.mysteel.com/m/26121809/A.html")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("MYSTEEL");
        verifyNoInteractions(syncService, steelxSyncService);
    }
}
