package com.leo.erp.market.web;

import com.leo.erp.common.api.ApiVersion;
import com.leo.erp.common.idempotent.IdempotencyRequired;
import com.leo.erp.common.api.PageQuery;
import com.leo.erp.common.api.PageResponse;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.web.BindPageQuery;
import com.leo.erp.market.service.SteelArticleQueryService;
import com.leo.erp.market.service.SteelQuoteSyncService;
import com.leo.erp.market.service.SteelxQuoteSyncService;
import com.leo.erp.market.service.SteelQuoteSyncService.SyncResult;
import com.leo.erp.market.web.dto.SteelQuoteSyncRequest;
import com.leo.erp.market.web.dto.SteelQuoteSyncRecordResponse;
import com.leo.erp.market.web.dto.SteelQuoteSyncResponse;
import com.leo.erp.security.permission.PermissionCodes;
import com.leo.erp.security.permission.RequirePermission;
import com.leo.erp.system.operationlog.support.OperationLoggable;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.data.domain.Page;

import java.time.LocalDate;
import java.time.ZoneId;

@Tag(name = "钢材行情同步")
@RestController
@org.springframework.validation.annotation.Validated
@IdempotencyRequired
@RequestMapping(ApiVersion.PREFIX + "/steel-quote-syncs")
public class SteelQuoteSyncController {

    private final SteelQuoteSyncService steelQuoteSyncService;
    private final SteelxQuoteSyncService steelxQuoteSyncService;
    private final SteelArticleQueryService articleQueryService;
    private final ZoneId zone;

    public SteelQuoteSyncController(SteelQuoteSyncService steelQuoteSyncService,
                                      SteelxQuoteSyncService steelxQuoteSyncService,
                                      SteelArticleQueryService articleQueryService,
                                      @Value("${leo.timezone:Asia/Shanghai}") String timezone) {
        this.steelQuoteSyncService = steelQuoteSyncService;
        this.steelxQuoteSyncService = steelxQuoteSyncService;
        this.articleQueryService = articleQueryService;
        this.zone = ZoneId.of(timezone);
    }

    @Operation(summary = "同步记录分页", description = "按抓取时间倒序返回已入库的行情文章记录")
    @GetMapping
    @RequirePermission(PermissionCodes.STEEL_QUOTE_SYNCS_READ)
    public PageResponse<SteelQuoteSyncRecordResponse> page(@BindPageQuery(sortFieldKey = "steel-quote") PageQuery query) {
        Page<SteelQuoteSyncRecordResponse> page = articleQueryService.pageSyncRecords(query);
        return PageResponse.from(page);
    }

    @Operation(summary = "手动同步行情", description = "抓取指定日期(默认今天)的行情文章并解密入库; 可传 periods(上午/中午/下午)只同步所选时段, 缺省同步当天全部时段; 也可直接传 Mysteel articleUrl 导入单篇文章; 重复同步同一文章幂等")
    @ApiResponse(responseCode = "202", description = "同步完成")
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    @OperationLoggable(moduleName = "钢材行情同步", actionType = "手动同步")
    @RequirePermission(PermissionCodes.STEEL_QUOTE_SYNCS_SYNC)
    public ResponseEntity<SteelQuoteSyncResponse> create(@Valid @RequestBody(required = false)
                                                         SteelQuoteSyncRequest request) {
        String articleUrl = request != null ? request.articleUrl() : null;
        if (articleUrl != null && !articleUrl.isBlank()) {
            if ("STEELX".equalsIgnoreCase(request.source())) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "按链接导入仅支持我的钢铁网(MYSTEEL)数据源");
            }
            SyncResult result = steelQuoteSyncService.syncByUrl(articleUrl);
            return ResponseEntity.accepted().body(new SteelQuoteSyncResponse(
                    result.articleId(), result.articleUrl(), result.articleDate(),
                    result.articleTime(), result.period(), java.util.List.of(result.period()),
                    result.rowCount(), result.created()));
        }
        LocalDate date = request != null && request.date() != null ? request.date() : LocalDate.now(zone);
        if (date.isAfter(LocalDate.now(zone))) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "不能同步未来日期的行情");
        }
        // 西本: 按地区同步(每天一个价), 忽略 periods
        if (request != null && "STEELX".equalsIgnoreCase(request.source())) {
            java.time.LocalDate steelxDate = request.date();
            java.util.List<SteelxQuoteSyncService.SyncResult> steelxResults =
                    (request.region() == null || request.region().isBlank())
                            ? steelxQuoteSyncService.syncAllRegions(steelxDate)
                            : java.util.List.of(steelxQuoteSyncService.syncRegion(request.region(), steelxDate));
            SteelxQuoteSyncService.SyncResult lastX = steelxResults.get(steelxResults.size() - 1);
            int rowsX = steelxResults.stream().mapToInt(SteelxQuoteSyncService.SyncResult::rowCount).sum();
            return ResponseEntity.accepted().body(new SteelQuoteSyncResponse(lastX.articleId(), lastX.articleUrl(),
                    lastX.articleDate(), "1000", "上午", java.util.List.of("上午"), rowsX, true));
        }
        java.util.List<String> requestedPeriods = request != null ? request.periods() : java.util.List.of();
        java.util.List<SyncResult> results = steelQuoteSyncService.syncAll(date, requestedPeriods);
        SyncResult last = results.get(results.size() - 1);
        java.util.List<String> periods = results.stream().map(SyncResult::period).distinct().toList();
        int rowCount = results.stream().mapToInt(SyncResult::rowCount).sum();
        boolean created = results.stream().anyMatch(SyncResult::created);
        return ResponseEntity.accepted().body(new SteelQuoteSyncResponse(last.articleId(), last.articleUrl(),
                last.articleDate(), last.articleTime(), last.period(), periods, rowCount, created));
    }
}
