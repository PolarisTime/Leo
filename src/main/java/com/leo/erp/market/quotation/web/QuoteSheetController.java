package com.leo.erp.market.quotation.web;

import com.leo.erp.common.api.ApiVersion;
import com.leo.erp.common.idempotent.IdempotencyRequired;
import com.leo.erp.common.validation.SnowflakeId;
import com.leo.erp.common.web.ResourceVersionPrecondition;
import com.leo.erp.common.api.PageQuery;
import com.leo.erp.common.api.PageResponse;
import com.leo.erp.common.api.Created;
import com.leo.erp.common.api.NoContent;
import com.leo.erp.common.api.ResponseSupport;
import com.leo.erp.common.web.BindPageQuery;
import com.leo.erp.market.quotation.QuotationProperties;
import com.leo.erp.market.quotation.service.QuoteSheetItemWrite;
import com.leo.erp.market.quotation.service.QuoteSheetService;
import com.leo.erp.market.quotation.web.dto.QuoteSheetItemOrderRequest;
import com.leo.erp.market.quotation.web.dto.QuoteSheetRequest;
import com.leo.erp.market.quotation.web.dto.QuoteSheetResponse;
import com.leo.erp.security.permission.PermissionCodes;
import com.leo.erp.security.permission.RequirePermission;
import com.leo.erp.security.support.SecurityPrincipal;
import com.leo.erp.system.operationlog.support.OperationLoggable;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@Tag(name = "比价报价单")
@RestController
@Validated
@IdempotencyRequired
@RequestMapping(ApiVersion.PREFIX + "/quote-sheets")
public class QuoteSheetController {

    private static final String VERSION_HEADER = ResourceVersionPrecondition.HEADER;
    private final QuoteSheetService quoteSheetService;
    private final QuotationProperties properties;

    public QuoteSheetController(QuoteSheetService quoteSheetService, QuotationProperties properties) {
        this.quoteSheetService = quoteSheetService;
        this.properties = properties;
    }

    @Operation(summary = "分页查询报价单")
    @GetMapping
    @RequirePermission(PermissionCodes.QUOTE_SHEETS_READ)
    public PageResponse<QuoteSheetResponse> page(
            @BindPageQuery(sortFieldKey = "quote-sheet") PageQuery query,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate orderDate,
            @RequestParam(required = false) @Positive Long projectId,
            @RequestParam(required = false) String keyword) {
        return PageResponse.from(quoteSheetService.page(query, orderDate, projectId, keyword));
    }

    @Operation(summary = "报价单详情")
    @GetMapping("/{id}")
    @RequirePermission(PermissionCodes.QUOTE_SHEETS_READ)
    public QuoteSheetResponse detail(@PathVariable @SnowflakeId Long id) {
        return quoteSheetService.detail(id);
    }

    @Operation(summary = "创建报价单")
    @PostMapping
    @Created
    @OperationLoggable(moduleName = "报单比价", actionType = "新增", businessNoFields = {"name"})
    @RequirePermission(PermissionCodes.QUOTE_SHEETS_CREATE)
    public ResponseEntity<QuoteSheetResponse> create(@Valid @RequestBody QuoteSheetRequest request) {
        return ResponseSupport.created("/quote-sheets", quoteSheetService.create(request));
    }

    @Operation(summary = "更新报价单",
            description = "未携带 brands/items 时仅更新表头; 携带时按整体替换处理(向后兼容)。"
                    + "写操作要求资源版本前置条件头 " + VERSION_HEADER + "; 缺少版本返回 428, 版本不匹配返回 412; 响应头回传最新版本。")
    @PutMapping("/{id}")
    @OperationLoggable(moduleName = "报单比价", actionType = "编辑", businessNoFields = {"name"}, recordIdField = "id")
    @RequirePermission(PermissionCodes.QUOTE_SHEETS_UPDATE)
    public ResponseEntity<QuoteSheetResponse> update(
            @AuthenticationPrincipal SecurityPrincipal principal,
            @PathVariable @SnowflakeId Long id,
            @Parameter(description = "资源版本(强比较), 如 3")
            @RequestHeader(value = VERSION_HEADER, required = false) String resourceVersion,
            @Valid @RequestBody QuoteSheetRequest request) {
        QuoteSheetResponse response = quoteSheetService.update(id, request,
                ResourceVersionPrecondition.parse(resourceVersion, properties.isRequireResourceVersion()),
                ownerId(principal));
        return withVersion(response, response.version());
    }

    @Operation(summary = "调整商品行顺序",
            description = "按请求 itemIds 的先后顺序排列这些行, 未列出的行保持原有相对顺序排在末尾; "
                    + "行号由服务端归一化为 1..N。itemIds 必须是十进制字符串(拒绝 JSON number), "
                    + "不属于该单据或重复的 id 返回 422。顺序未变化时不写库、不推进版本(PUT 幂等)。"
                    + "要求 " + VERSION_HEADER + "; 缺少版本返回 428, 版本不匹配返回 412; 响应头回传最新版本。")
    @PutMapping("/{id}/item-order")
    @OperationLoggable(moduleName = "报单比价", actionType = "调整行序", recordIdField = "id")
    @RequirePermission(PermissionCodes.QUOTE_SHEETS_UPDATE)
    public ResponseEntity<QuoteSheetResponse> reorderItems(
            @AuthenticationPrincipal SecurityPrincipal principal,
            @PathVariable @SnowflakeId Long id,
            @Parameter(description = "资源版本(强比较), 如 3")
            @RequestHeader(value = VERSION_HEADER, required = false) String resourceVersion,
            @Valid @RequestBody QuoteSheetItemOrderRequest request) {
        QuoteSheetResponse response = quoteSheetService.reorderItems(id, request.itemIds(),
                ResourceVersionPrecondition.parse(resourceVersion, properties.isRequireResourceVersion()),
                ownerId(principal));
        return withVersion(response, response.version());
    }

    @Operation(summary = "删除报价单")
    @DeleteMapping("/{id}")
    @NoContent
    @OperationLoggable(moduleName = "报单比价", actionType = "删除", recordIdField = "id")
    @RequirePermission(PermissionCodes.QUOTE_SHEETS_DELETE)
    public ResponseEntity<Void> delete(@PathVariable @SnowflakeId Long id) {
        quoteSheetService.delete(id);
        return ResponseSupport.noContent();
    }

    @Operation(summary = "新增商品行",
            description = "要求 " + VERSION_HEADER + "; 缺少版本返回 428, 版本不匹配返回 412; 响应头回传单据最新版本。")
    @PostMapping("/{id}/items")
    @Created
    @OperationLoggable(moduleName = "报单比价", actionType = "新增商品行", recordIdField = "id")
    @RequirePermission(PermissionCodes.QUOTE_SHEETS_UPDATE)
    public ResponseEntity<QuoteSheetResponse.ItemResponse> addItem(
            @AuthenticationPrincipal SecurityPrincipal principal,
            @PathVariable @SnowflakeId Long id,
            @Parameter(description = "资源版本(强比较), 如 3")
            @RequestHeader(value = VERSION_HEADER, required = false) String resourceVersion,
            @Valid @RequestBody QuoteSheetRequest.ItemRequest request) {
        QuoteSheetItemWrite write = quoteSheetService.addItem(id, request,
                ResourceVersionPrecondition.parse(resourceVersion, properties.isRequireResourceVersion()),
                ownerId(principal));
        ResponseEntity<QuoteSheetResponse.ItemResponse> created =
                ResponseSupport.created("/quote-sheets/" + id + "/items", write.item());
        return ResponseEntity.status(HttpStatus.CREATED)
                .location(created.getHeaders().getLocation())
                .header(VERSION_HEADER, String.valueOf(write.version()))
                .body(write.item());
    }

    @Operation(summary = "整行替换商品行",
            description = "要求 " + VERSION_HEADER + "; 缺少版本返回 428, 版本不匹配返回 412; 响应头回传单据最新版本。")
    @PutMapping("/{id}/items/{itemId}")
    @OperationLoggable(moduleName = "报单比价", actionType = "编辑商品行", recordIdField = "id")
    @RequirePermission(PermissionCodes.QUOTE_SHEETS_UPDATE)
    public ResponseEntity<QuoteSheetResponse.ItemResponse> updateItem(
            @AuthenticationPrincipal SecurityPrincipal principal,
            @PathVariable @SnowflakeId Long id,
            @PathVariable @SnowflakeId Long itemId,
            @Parameter(description = "资源版本(强比较), 如 3")
            @RequestHeader(value = VERSION_HEADER, required = false) String resourceVersion,
            @Valid @RequestBody QuoteSheetRequest.ItemRequest request) {
        QuoteSheetItemWrite write = quoteSheetService.updateItem(id, itemId, request,
                ResourceVersionPrecondition.parse(resourceVersion, properties.isRequireResourceVersion()),
                ownerId(principal));
        return withVersion(write.item(), write.version());
    }

    @Operation(summary = "删除商品行",
            description = "要求 " + VERSION_HEADER + "; 缺少版本返回 428, 版本不匹配返回 412; 响应头回传单据最新版本。")
    @DeleteMapping("/{id}/items/{itemId}")
    @NoContent
    @OperationLoggable(moduleName = "报单比价", actionType = "删除商品行", recordIdField = "id")
    @RequirePermission(PermissionCodes.QUOTE_SHEETS_UPDATE)
    public ResponseEntity<Void> deleteItem(
            @AuthenticationPrincipal SecurityPrincipal principal,
            @PathVariable @SnowflakeId Long id,
            @PathVariable @SnowflakeId Long itemId,
            @Parameter(description = "资源版本(强比较), 如 3")
            @RequestHeader(value = VERSION_HEADER, required = false) String resourceVersion) {
        Long version = quoteSheetService.deleteItem(id, itemId,
                ResourceVersionPrecondition.parse(resourceVersion, properties.isRequireResourceVersion()),
                ownerId(principal));
        return ResponseEntity.noContent().header(VERSION_HEADER, String.valueOf(version)).build();
    }

    private static <T> ResponseEntity<T> withVersion(T body, Long version) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok();
        if (version != null) {
            builder.header(VERSION_HEADER, version.toString());
        }
        return builder.body(body);
    }

    private Long ownerId(SecurityPrincipal principal) {
        return principal == null ? 0L : principal.id();
    }
}
