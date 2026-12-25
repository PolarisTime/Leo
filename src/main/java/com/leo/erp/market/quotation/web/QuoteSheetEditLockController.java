package com.leo.erp.market.quotation.web;

import com.leo.erp.common.api.ApiVersion;
import com.leo.erp.common.validation.SnowflakeId;
import com.leo.erp.common.api.NoContent;
import com.leo.erp.common.api.ResponseSupport;
import com.leo.erp.market.quotation.service.QuoteSheetEditLockService;
import com.leo.erp.market.quotation.web.dto.QuoteSheetEditLockResponse;
import com.leo.erp.security.permission.PermissionCodes;
import com.leo.erp.security.permission.RequirePermission;
import com.leo.erp.security.support.SecurityPrincipal;
import com.leo.erp.system.operationlog.support.SkipOperationLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "比价报价单编辑锁")
@RestController
@Validated
@RequestMapping(ApiVersion.PREFIX + "/quote-sheets/{id}/edit-locks")
public class QuoteSheetEditLockController {

    private final QuoteSheetEditLockService service;

    public QuoteSheetEditLockController(QuoteSheetEditLockService service) {
        this.service = service;
    }

    @Operation(summary = "签出/续约编辑锁",
            description = """
                    幂等: 本人已持有则续约; 他人未过期返回 409; 已过期允许抢占。
                    显式强制接管(force=true)时, 即使他人锁未过期也可接管, 服务端会记录操作日志。
                    签出/续约使用数据库行级排他锁, 多副本部署下同样正确。""")
    @PostMapping
    @SkipOperationLog(reason = "编辑锁签出/续约心跳高频触发，不写入操作日志；强制接管由服务层记录技术日志")
    @RequirePermission(PermissionCodes.QUOTE_SHEETS_UPDATE)
    public QuoteSheetEditLockResponse acquire(
            @AuthenticationPrincipal SecurityPrincipal principal,
            @PathVariable @SnowflakeId Long id,
            @Parameter(description = "强制接管未过期的他人锁(需二次确认)", example = "false")
            @RequestParam(value = "force", defaultValue = "false") boolean force) {
        SecurityPrincipal current = principal == null ? SecurityPrincipal.system() : principal;
        return service.acquire(id, current.id(), current.username(), force);
    }

    @Operation(summary = "查询当前编辑锁", description = "无锁或已过期返回 200 + locked=false")
    @GetMapping
    @RequirePermission(PermissionCodes.QUOTE_SHEETS_READ)
    public QuoteSheetEditLockResponse find(@AuthenticationPrincipal SecurityPrincipal principal,
                                           @PathVariable @SnowflakeId Long id) {
        return service.find(id, principal == null ? 0L : principal.id());
    }

    @Operation(summary = "释放编辑锁", description = "本人释放返回 204; 非本人返回 409")
    @DeleteMapping
    @NoContent
    @SkipOperationLog(reason = "编辑锁释放属会话级控制，不写入操作日志")
    @RequirePermission(PermissionCodes.QUOTE_SHEETS_UPDATE)
    public ResponseEntity<Void> release(@AuthenticationPrincipal SecurityPrincipal principal,
                                        @PathVariable @SnowflakeId Long id) {
        service.release(id, principal == null ? 0L : principal.id());
        return ResponseSupport.noContent();
    }
}
