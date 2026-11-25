package com.leo.erp.finance.openingbalance.web;

import com.leo.erp.common.api.ApiVersion;
import com.leo.erp.common.api.Created;
import com.leo.erp.common.api.NoContent;
import com.leo.erp.common.api.PageQuery;
import com.leo.erp.common.api.PageResponse;
import com.leo.erp.common.api.ResponseSupport;
import com.leo.erp.common.idempotent.IdempotencyRequired;
import com.leo.erp.common.support.ModuleKeys;
import com.leo.erp.common.validation.SnowflakeId;
import com.leo.erp.common.web.BindPageQuery;
import com.leo.erp.common.web.ResourceVersionPrecondition;
import com.leo.erp.common.web.dto.StatusUpdateRequest;
import com.leo.erp.finance.openingbalance.ProjectOpeningBalanceProperties;
import com.leo.erp.finance.openingbalance.service.ProjectOpeningBalanceService;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceOptionResponse;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceRequest;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceResponse;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceSummaryResponse;
import com.leo.erp.security.permission.PermissionCodes;
import com.leo.erp.security.permission.RequirePermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@Tag(name = "项目期初往来")
@RestController
@Validated
@IdempotencyRequired
@RequestMapping(ApiVersion.PREFIX + "/project-opening-balances")
public class ProjectOpeningBalanceController {

    private static final String VERSION_HEADER = ResourceVersionPrecondition.HEADER;

    private final ProjectOpeningBalanceService service;
    private final ProjectOpeningBalanceProperties properties;

    public ProjectOpeningBalanceController(ProjectOpeningBalanceService service,
                                           ProjectOpeningBalanceProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @Operation(summary = "分页查询项目期初往来")
    @GetMapping
    @RequirePermission(PermissionCodes.PROJECT_OPENING_BALANCES_READ)
    public PageResponse<ProjectOpeningBalanceResponse> page(
            @BindPageQuery(sortFieldKey = ModuleKeys.PROJECT_OPENING_BALANCE) PageQuery query,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @Positive Long projectId,
            @RequestParam(required = false) @Positive Long customerId,
            @RequestParam(required = false) @Positive Long settlementCompanyId,
            @RequestParam(required = false) String balanceType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return PageResponse.from(service.page(
                query, keyword, projectId, customerId, settlementCompanyId, balanceType, status, startDate, endDate));
    }

    @Operation(summary = "汇总查询项目期初往来")
    @GetMapping("/summary")
    @RequirePermission(PermissionCodes.PROJECT_OPENING_BALANCES_READ)
    public ProjectOpeningBalanceSummaryResponse summary(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @Positive Long projectId,
            @RequestParam(required = false) @Positive Long customerId,
            @RequestParam(required = false) @Positive Long settlementCompanyId,
            @RequestParam(required = false) String balanceType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return service.summary(
                keyword, projectId, customerId, settlementCompanyId, balanceType, status, startDate, endDate);
    }

    @Operation(summary = "查询收款单可核销的项目期初欠款候选")
    @GetMapping("/allocatable")
    @RequirePermission(PermissionCodes.RECEIPTS_READ)
    public List<ProjectOpeningBalanceOptionResponse> allocatable(
            @RequestParam(required = false) @Positive Long projectId,
            @RequestParam(required = false) @Positive Long customerId,
            @RequestParam(required = false) @Positive Long settlementCompanyId) {
        return service.listAllocatable(projectId, customerId, settlementCompanyId);
    }

    @Operation(summary = "查询项目期初往来详情")
    @GetMapping("/{id}")
    @RequirePermission(PermissionCodes.PROJECT_OPENING_BALANCES_READ)
    public ProjectOpeningBalanceResponse detail(@PathVariable @SnowflakeId Long id) {
        return service.detail(id);
    }

    @Operation(summary = "创建项目期初往来")
    @PostMapping
    @Created
    @RequirePermission(PermissionCodes.PROJECT_OPENING_BALANCES_CREATE)
    public ResponseEntity<ProjectOpeningBalanceResponse> create(
            @Valid @RequestBody ProjectOpeningBalanceRequest request) {
        return ResponseSupport.created("/project-opening-balances", service.create(request));
    }

    @Operation(summary = "更新项目期初往来",
            description = "仅草稿态允许更新，要求携带版本前置条件头 " + VERSION_HEADER + "。")
    @PutMapping("/{id}")
    @RequirePermission(PermissionCodes.PROJECT_OPENING_BALANCES_UPDATE)
    public ResponseEntity<ProjectOpeningBalanceResponse> update(
            @PathVariable @SnowflakeId Long id,
            @Parameter(description = "资源版本(强比较), 取详情/列表响应的 version 字段")
            @RequestHeader(value = VERSION_HEADER, required = false) String resourceVersion,
            @Valid @RequestBody ProjectOpeningBalanceRequest request) {
        ProjectOpeningBalanceResponse response = service.update(
                id,
                request,
                ResourceVersionPrecondition.parse(resourceVersion, properties.isRequireResourceVersion())
        );
        return withVersion(response, response.version());
    }

    @Operation(summary = "确认锁定或反确认解锁项目期初往来",
            description = "DRAFT -> CONFIRMED 生效锁定；CONFIRMED -> DRAFT 解锁仅在未被收款单核销/引用时允许。")
    @PatchMapping("/{id}/status")
    @RequirePermission(PermissionCodes.PROJECT_OPENING_BALANCES_CONFIRM)
    public ResponseEntity<ProjectOpeningBalanceResponse> updateStatus(
            @PathVariable @SnowflakeId Long id,
            @Valid @RequestBody StatusUpdateRequest request) {
        ProjectOpeningBalanceResponse response = service.updateStatus(id, request.status());
        return withVersion(response, response.version());
    }

    @Operation(summary = "删除项目期初往来（软删，仅草稿态）")
    @DeleteMapping("/{id}")
    @NoContent
    @RequirePermission(PermissionCodes.PROJECT_OPENING_BALANCES_DELETE)
    public ResponseEntity<Void> delete(@PathVariable @SnowflakeId Long id) {
        service.delete(id);
        return ResponseSupport.noContent();
    }

    private static <T> ResponseEntity<T> withVersion(T body, Long version) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok();
        if (version != null) {
            builder.header(VERSION_HEADER, version.toString());
        }
        return builder.body(body);
    }
}
