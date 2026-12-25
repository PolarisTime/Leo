package com.leo.erp.sales.order.service;

import com.leo.erp.common.api.PageFilter;
import com.leo.erp.common.api.PageQuery;
import com.leo.erp.common.charge.service.DocumentChargeItemService;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.sales.order.config.SalesOrderRetryProperties;
import com.leo.erp.sales.order.domain.entity.SalesOrder;
import com.leo.erp.sales.order.domain.entity.SalesOrderItem;
import com.leo.erp.sales.order.repository.SalesOrderRepository;
import com.leo.erp.sales.order.web.dto.SalesOrderItemRequest;
import com.leo.erp.sales.order.web.dto.SalesOrderRequest;
import com.leo.erp.sales.order.web.dto.SalesOrderResponse;
import com.leo.erp.security.permission.PermissionChecker;
import com.leo.erp.security.permission.PermissionCodes;
import com.leo.erp.security.support.SecurityPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * SalesOrderService 极端情况测试。
 */
@ExtendWith(MockitoExtension.class)
class SalesOrderServiceTest {

    @Mock
    private SalesOrderRepository repository;

    @Mock
    private SnowflakeIdGenerator idGenerator;

    @Mock
    private DocumentChargeItemService documentChargeItemService;

    @Mock
    private SalesOrderQueryService queryService;

    @Mock
    private SalesOrderMutationGuardService mutationGuardService;

    @Mock
    private SalesOrderWorkflowService workflowService;

    @Mock
    private PermissionChecker permissionChecker;

    @Mock
    private SalesOrderPriceRuleService priceRuleService;

    @Mock
    private TransactionTemplate transactionTemplate;

    @Mock
    private SalesOrderRetryProperties salesOrderRetryProperties;

    @Mock
    private com.leo.erp.sales.order.repository.SalesOrderItemRepository salesOrderItemRepository;

    @InjectMocks
    private SalesOrderService service;

    @BeforeEach
    void grantFieldPermissionsByDefault() {
        // 默认放行字段级权限，避免影响与字段权限无关的既有用例。
        lenient().when(permissionChecker.has(anyString())).thenReturn(true);
        // 事务模板按回调直通执行：本类只关心业务分支，不关心事务与重试本身
        // （重试行为见 SalesOrderServiceOptimisticLockRetryTest）。注意 @InjectMocks 在 @BeforeEach
        // 之前完成注入，构造期读到的 maxAttempts 是 mock 默认 0（<=1 → 禁用重试），本类用例均单次执行。
        lenient().doAnswer(invocation -> invocation
                .getArgument(0, TransactionCallback.class)
                .doInTransaction(null))
                .when(transactionTemplate)
                .execute(any());
    }

    private SalesOrderRequest request(String orderNo, String status) {
        return new SalesOrderRequest(
                orderNo, null, null, "CUST001", 10L, "客户A", 20L, "项目A", null, null,
                LocalDate.of(2026, 8, 1), "销售员A", status, null, List.of(), List.of(), false);
    }

    private SalesOrder entity(Long ownerUserId, String status) {
        SalesOrder entity = new SalesOrder();
        entity.setId(5L);
        entity.setOrderNo("SO001");
        entity.setOwnerUserId(ownerUserId);
        entity.setStatus(status);
        return entity;
    }

    private void loginAs(Long userId) {
        SecurityPrincipal principal = mock(SecurityPrincipal.class);
        lenient().when(principal.id()).thenReturn(userId);
        Authentication auth = mock(Authentication.class);
        lenient().when(auth.isAuthenticated()).thenReturn(true);
        lenient().when(auth.getPrincipal()).thenReturn(principal);
        // 授予全局通配，避免状态变更的受控动作权限门禁干扰单元测试的数据/流程断言。
        lenient().when(auth.getAuthorities())
                .thenReturn((java.util.Collection) List.of(
                        new org.springframework.security.core.authority.SimpleGrantedAuthority(
                                PermissionCodes.WILDCARD)));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
    }

    @org.junit.jupiter.api.AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // ---------- page 委派 ----------

    @Test
    void page_shouldDelegateToQueryServiceWithDefaults() {
        PageQuery query = new PageQuery(0, 30, null, null);
        PageFilter filter = PageFilter.of(null, null, null, null, null, null, null);
        Page<SalesOrderResponse> expected = mock(Page.class);
        when(queryService.page(query, filter, null, null)).thenReturn(expected);

        Page<SalesOrderResponse> result = service.page(query, filter, null);

        assertThat(result).isSameAs(expected);
    }

    @Test
    void page_withPendingOnlyFilter_shouldPassThroughAllArguments() {
        PageQuery query = new PageQuery(0, 30, null, null);
        PageFilter filter = PageFilter.of(null, null, null, null, null, null, null);
        Page<SalesOrderResponse> expected = mock(Page.class);
        when(queryService.page(query, filter, "kw", true)).thenReturn(expected);

        Page<SalesOrderResponse> result = service.page(query, filter, "kw", true);

        assertThat(result).isSameAs(expected);
    }

    // ---------- 出库导入候选 ----------

    @Test
    void outboundImportCandidates_shouldDelegateToQueryService() {
        PageQuery query = mock(PageQuery.class);
        PageFilter filter = mock(PageFilter.class);
        Page<SalesOrderResponse> expected = mock(Page.class);
        when(queryService.outboundImportCandidates(query, filter)).thenReturn(expected);

        Page<SalesOrderResponse> result = service.outboundImportCandidates(query, filter);

        assertThat(result).isSameAs(expected);
    }

    // ---------- 单号/导入校验 ----------

    @Test
    void validateCreate_shouldRejectDuplicateOrderNo() {
        when(repository.existsByOrderNoAndDeletedFlagFalse("SO001")).thenReturn(true);

        assertThatThrownBy(() -> service.validateCreate(request("SO001", StatusConstants.DRAFT)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("订单号已存在");
    }

    @Test
    void validateCreate_shouldAcceptNullStatus() {
        when(repository.existsByOrderNoAndDeletedFlagFalse("SO001")).thenReturn(false);

        service.validateCreate(request("SO001", null));
    }

    @Test
    void validateCreate_shouldRejectNonDraftStatus() {
        when(repository.existsByOrderNoAndDeletedFlagFalse("SO001")).thenReturn(false);

        assertThatThrownBy(() -> service.validateCreate(request("SO001", StatusConstants.AUDITED)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("只能保存为草稿");
    }

    @Test
    void validateUpdate_shouldRejectNotOwnedByCurrentUser() {
        loginAs(1L);
        SalesOrder entity = entity(999L, StatusConstants.DRAFT); // 属于他人

        assertThatThrownBy(() -> service.validateUpdate(entity, request("SO001", StatusConstants.DRAFT)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("本人负责");
    }

    @Test
    void validateUpdate_shouldRejectUnauthenticatedUser() {
        SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);

        assertThatThrownBy(() -> service.validateUpdate(entity, request("SO001", StatusConstants.DRAFT)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无法识别当前登录账号");
    }

    @Test
    void validateUpdate_shouldRejectChangedDuplicateNo() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);
        when(repository.existsByOrderNoAndDeletedFlagFalse("SO999")).thenReturn(true);

        assertThatThrownBy(() -> service.validateUpdate(entity, request("SO999", StatusConstants.DRAFT)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void validateUpdate_shouldPassWhenOwnedAndNoDuplicate() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);

        service.validateUpdate(entity, request("SO001", StatusConstants.DRAFT)); // 不抛
    }

    // ---------- 删除/状态守卫委派与事件顺序 ----------

    @Test
    void beforeDelete_shouldDelegateToMutationGuard() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.AUDITED);
        doThrow(new BusinessException(ErrorCode.BUSINESS_ERROR, "已使用"))
                .when(mutationGuardService).assertDeletable(entity);

        assertThatThrownBy(() -> service.beforeDelete(entity)).isInstanceOf(BusinessException.class);
        verify(mutationGuardService).assertDeletable(entity);
    }

    @Test
    void afterDelete_shouldDetachSourceReferencesThenRemoveChargesAndPublish() {
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);

        service.afterDelete(entity);

        // 软删除后必须先解绑本单明细的来源引用(与 V204 同口径), 否则已删除的销售订单
        // 仍会锁死采购订单/采购入库明细
        verify(salesOrderItemRepository).detachSourceReferencesOfDeletedOrder(entity.getId());
        InOrder inOrder = inOrder(salesOrderItemRepository, documentChargeItemService, workflowService);
        inOrder.verify(salesOrderItemRepository).detachSourceReferencesOfDeletedOrder(entity.getId());
        inOrder.verify(documentChargeItemService).removeAll("sales-order", 5L);
        inOrder.verify(workflowService).publishDeleted(entity);
    }

    @Test
    void beforeStatusUpdate_shouldDelegateToMutationGuard() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);
        doThrow(new BusinessException(ErrorCode.BUSINESS_ERROR, "已使用"))
                .when(mutationGuardService).assertStatusTransitionAllowed(
                        entity, StatusConstants.DRAFT, StatusConstants.SALES_COMPLETED);

        assertThatThrownBy(() -> service.beforeStatusUpdate(
                entity, StatusConstants.DRAFT, StatusConstants.SALES_COMPLETED))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已使用");
    }

    // ---------- completeSalesOrder ----------

    @Test
    void completeSalesOrder_shouldRejectWhenOrderNotFound() {
        when(repository.findForUpdateByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.completeSalesOrder(5L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("销售订单不存在");
        verifyNoInteractions(workflowService);
    }

    @Test
    void completeSalesOrder_shouldDelegateOwnedOrderToWorkflow() {
        loginAs(1L);
        SalesOrder order = entity(1L, StatusConstants.DELIVERY_VERIFICATION);
        when(repository.findForUpdateByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(order));
        SalesOrderResponse response = mock(SalesOrderResponse.class);
        when(workflowService.completeSalesOrder(order)).thenReturn(response);

        SalesOrderResponse result = service.completeSalesOrder(5L);

        assertThat(result).isSameAs(response);
    }

    // ---------- apply / save 委派 ----------

    @Test
    void apply_shouldDelegateToWorkflowWithIdSupplier() {
        loginAs(1L);
        SalesOrder entity = new SalesOrder();
        entity.setId(5L);
        SalesOrderRequest req = request("SO001", StatusConstants.DRAFT);

        service.apply(entity, req);

        verify(workflowService).apply(eq(entity), eq(req), any());
    }

    @Test
    void saveCreatedEntity_shouldDelegateToWorkflow() {
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);
        when(workflowService.saveCreated(entity, request("SO001", StatusConstants.DRAFT))).thenReturn(entity);

        assertThat(service.saveCreatedEntity(entity, request("SO001", StatusConstants.DRAFT))).isSameAs(entity);
    }

    @Test
    void saveUpdatedEntity_shouldDelegateToWorkflow() {
        SalesOrder entity = entity(1L, StatusConstants.AUDITED);
        when(workflowService.saveUpdated(entity, request("SO001", StatusConstants.AUDITED))).thenReturn(entity);

        assertThat(service.saveUpdatedEntity(entity, request("SO001", StatusConstants.AUDITED))).isSameAs(entity);
    }

    @Test
    void saveStatusEntity_shouldDelegateToWorkflow() {
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);
        when(workflowService.saveStatus(entity)).thenReturn(entity);

        assertThat(service.saveStatusEntity(entity)).isSameAs(entity);
    }

    // ---------- 允许写最终状态 ----------

    @Test
    void allowRequestToWriteFinalStatus_shouldAllowDeliveryVerification() {
        SalesOrder entity = entity(1L, StatusConstants.DELIVERY_VERIFICATION);
        SalesOrderRequest req = request("SO001", StatusConstants.DELIVERY_VERIFICATION);

        boolean allowed = service.allowRequestToWriteFinalStatus(
                entity, req, Optional.of(StatusConstants.DELIVERY_VERIFICATION));

        assertThat(allowed).isTrue();
    }

    @Test
    void allowRequestToWriteFinalStatus_shouldRejectOtherStatuses() {
        SalesOrder entity = entity(1L, StatusConstants.AUDITED);
        SalesOrderRequest req = request("SO001", StatusConstants.AUDITED);

        boolean allowed = service.allowRequestToWriteFinalStatus(entity, req, Optional.empty());

        assertThat(allowed).isFalse();
    }

    // ---------- 显式状态断言序列（原基类内联） ----------

    @Test
    void update_shouldRejectIllegalStatusTransitionAfterApply() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.AUDITED);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));
        when(mutationGuardService.allowsProtectedUpdate(eq(entity), any())).thenReturn(true);
        doAnswer(invocation -> {
            entity.setStatus(StatusConstants.SALES_COMPLETED);
            return null;
        }).when(workflowService).apply(eq(entity), any(), any());

        assertThatThrownBy(() -> service.update(5L, request("SO001", null), null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能从「已审核」变更为「完成销售」");

        verify(workflowService, never()).saveUpdated(any(), any());
    }

    @Test
    void update_shouldRejectUnitPriceChangeWithoutPermission() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);
        SalesOrderItem existingItem = new SalesOrderItem();
        existingItem.setId(11L);
        existingItem.setUnitPrice(new BigDecimal("100.00"));
        entity.setItems(new ArrayList<>(List.of(existingItem)));
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));
        when(mutationGuardService.allowsProtectedUpdate(eq(entity), any())).thenReturn(true);
        when(permissionChecker.has(PermissionCodes.SALES_ORDERS_UPDATE_UNIT_PRICE)).thenReturn(false);

        SalesOrderItemRequest item = new SalesOrderItemRequest(
                11L, "M001", "品牌", "品类", "材质", "规格", "9米", "吨",
                null, 100L, "仓库", "批号", 5, "件", BigDecimal.ONE, 0, BigDecimal.TEN,
                new BigDecimal("200.00"), new BigDecimal("2000.00"));
        SalesOrderRequest request = new SalesOrderRequest(
                "SO001", null, null, "CUST001", 10L, "客户A", 20L, "项目A", null, null,
                LocalDate.of(2026, 8, 1), "销售员A", "DRAFT", null,
                List.of(item), List.of(), false);

        assertThatThrownBy(() -> service.update(5L, request, null))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("sales-orders:update:unit-price");

        verify(workflowService, never()).saveUpdated(any(), any());
    }

    @Test
    void update_shouldRejectOmittedItemIdWithNonZeroUnitPriceWithoutPermission() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);
        SalesOrderItem existingItem = new SalesOrderItem();
        existingItem.setId(11L);
        existingItem.setUnitPrice(new BigDecimal("100.00"));
        entity.setItems(new ArrayList<>(List.of(existingItem)));
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));
        when(mutationGuardService.allowsProtectedUpdate(eq(entity), any())).thenReturn(true);
        when(permissionChecker.has(PermissionCodes.SALES_ORDERS_UPDATE_UNIT_PRICE)).thenReturn(false);

        // 省略 id（删旧加新）试图以修改后的单价绕过 sales-orders:update:unit-price
        SalesOrderItemRequest omittedIdItem = new SalesOrderItemRequest(
                null, "M001", "品牌", "品类", "材质", "规格", "9米", "吨",
                null, 100L, "仓库", "批号", 5, "件", BigDecimal.ONE, 0, BigDecimal.TEN,
                new BigDecimal("200.00"), new BigDecimal("2000.00"));
        SalesOrderRequest request = new SalesOrderRequest(
                "SO001", null, null, "CUST001", 10L, "客户A", 20L, "项目A", null, null,
                LocalDate.of(2026, 8, 1), "销售员A", "DRAFT", null,
                List.of(omittedIdItem), List.of(), false);

        assertThatThrownBy(() -> service.update(5L, request, null))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("sales-orders:update:unit-price");

        verify(workflowService, never()).saveUpdated(any(), any());
    }

    @Test
    void update_shouldAllowUnchangedExistingPriceAndZeroPriceNewItemWithoutPermission() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);
        SalesOrderItem existingItem = new SalesOrderItem();
        existingItem.setId(11L);
        existingItem.setUnitPrice(new BigDecimal("100.00"));
        existingItem.setAmount(new BigDecimal("1000.00"));
        entity.setItems(new ArrayList<>(List.of(existingItem)));
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));
        when(mutationGuardService.allowsProtectedUpdate(eq(entity), any())).thenReturn(true);
        when(permissionChecker.has(PermissionCodes.SALES_ORDERS_UPDATE_UNIT_PRICE)).thenReturn(false);
        when(workflowService.saveUpdated(eq(entity), any())).thenReturn(entity);
        when(documentChargeItemService.list("sales-order", 5L)).thenReturn(List.of());
        when(documentChargeItemService.sumAmount(List.of())).thenReturn(BigDecimal.ZERO);
        SalesOrderResponse refreshed = mock(SalesOrderResponse.class);
        when(queryService.toDetailResponse(entity)).thenReturn(refreshed);

        SalesOrderItemRequest kept = new SalesOrderItemRequest(
                11L, "M001", "品牌", "品类", "材质", "规格", "9米", "吨",
                null, 100L, "仓库", "批号", 8, "件", BigDecimal.ONE, 0, BigDecimal.TEN,
                new BigDecimal("100.00"), new BigDecimal("1000.00"));
        SalesOrderItemRequest zeroPriceNew = new SalesOrderItemRequest(
                null, "M002", "品牌", "品类", "材质", "规格", "9米", "吨",
                null, 100L, "仓库", "批号", 2, "件", BigDecimal.ONE, 0, BigDecimal.ONE,
                BigDecimal.ZERO, BigDecimal.ZERO);
        SalesOrderRequest request = new SalesOrderRequest(
                "SO001", null, null, "CUST001", 10L, "客户A", 20L, "项目A", null, null,
                LocalDate.of(2026, 8, 1), "销售员A", "DRAFT", null,
                List.of(kept, zeroPriceNew), List.of(), false);

        SalesOrderResponse result = service.update(5L, request, null);

        assertThat(result).isSameAs(refreshed);
        verify(workflowService).saveUpdated(eq(entity), any());
    }

    @Test
    void create_shouldSyncChargesRecalculateTotalAndReturnRefreshedDetail() {
        loginAs(1L);
        when(idGenerator.nextId()).thenReturn(88L);
        when(repository.existsByOrderNoAndDeletedFlagFalse("88")).thenReturn(false);
        SalesOrder persisted = entity(1L, StatusConstants.DRAFT);
        persisted.setId(88L);
        persisted.setVersion(1L);
        SalesOrderItem item = new SalesOrderItem();
        item.setAmount(new BigDecimal("10000.00"));
        persisted.setItems(new ArrayList<>(List.of(item)));
        when(workflowService.saveCreated(any(SalesOrder.class), any())).thenReturn(persisted);
        when(repository.findByIdAndDeletedFlagFalse(88L)).thenReturn(Optional.of(persisted));
        var chargeReq = new com.leo.erp.common.charge.api.DocumentChargeItemRequest(
                null, "装车费", null, new BigDecimal("450.00"), "元", null);
        var chargeResp = new com.leo.erp.common.charge.api.DocumentChargeItemResponse(
                1L, 1, "装车费", null, new BigDecimal("450.00"), "元", null);
        when(documentChargeItemService.list("sales-order", 88L)).thenReturn(List.of(chargeResp));
        when(documentChargeItemService.sumAmount(List.of(chargeResp))).thenReturn(new BigDecimal("450.00"));
        SalesOrderResponse stale = mock(SalesOrderResponse.class);
        when(stale.id()).thenReturn(88L);
        SalesOrderResponse refreshed = mock(SalesOrderResponse.class);
        when(queryService.toDetailResponse(persisted)).thenReturn(stale, refreshed);

        SalesOrderRequest request = new SalesOrderRequest(
                null, null, null, "CUST001", 10L, "客户A", 20L, "项目A", null, null,
                LocalDate.of(2026, 8, 1), "销售员A", StatusConstants.DRAFT, null,
                List.of(), List.of(chargeReq), false);

        SalesOrderResponse result = service.create(request);

        assertThat(result).isSameAs(refreshed);
        assertThat(persisted.getTotalAmount()).isEqualByComparingTo("10450.00");
        InOrder inOrder = inOrder(documentChargeItemService, repository, queryService);
        inOrder.verify(documentChargeItemService).sync("sales-order", 88L, List.of(chargeReq));
        inOrder.verify(repository).flush();
        inOrder.verify(queryService).toDetailResponse(persisted);
    }

    @Test
    void update_shouldRecalculateGoodsPlusChargesWithoutSubtractingOldCharges() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);
        SalesOrderItem item = new SalesOrderItem();
        item.setId(11L);
        item.setAmount(new BigDecimal("10000.00"));
        entity.setItems(new ArrayList<>(List.of(item)));
        entity.setTotalAmount(new BigDecimal("10000.00"));
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));
        when(mutationGuardService.allowsProtectedUpdate(eq(entity), any())).thenReturn(true);
        when(workflowService.saveUpdated(eq(entity), any())).thenReturn(entity);
        var chargeReq = new com.leo.erp.common.charge.api.DocumentChargeItemRequest(
                null, "吊装费", null, new BigDecimal("300.00"), "元", null);
        var chargeResp = new com.leo.erp.common.charge.api.DocumentChargeItemResponse(
                2L, 1, "吊装费", null, new BigDecimal("300.00"), "元", null);
        when(documentChargeItemService.list("sales-order", 5L)).thenReturn(List.of(chargeResp));
        when(documentChargeItemService.sumAmount(List.of(chargeResp))).thenReturn(new BigDecimal("300.00"));
        SalesOrderResponse refreshed = mock(SalesOrderResponse.class);
        when(queryService.toDetailResponse(entity)).thenReturn(refreshed);

        SalesOrderRequest request = new SalesOrderRequest(
                "SO001", null, null, "CUST001", 10L, "客户A", 20L, "项目A", null, null,
                LocalDate.of(2026, 8, 1), "销售员A", StatusConstants.DRAFT, null,
                List.of(), List.of(chargeReq), false);

        SalesOrderResponse result = service.update(5L, request, null);

        assertThat(result).isSameAs(refreshed);
        assertThat(entity.getTotalAmount()).isEqualByComparingTo("10300.00");
        verify(documentChargeItemService).sync("sales-order", 5L, List.of(chargeReq));
    }

    @Test
    void update_shouldRejectWritingFinalStatusThroughSave() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.SALES_COMPLETED);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));
        when(mutationGuardService.allowsProtectedUpdate(eq(entity), any())).thenReturn(true);
        doAnswer(invocation -> {
            entity.setStatus(StatusConstants.DELIVERY_VERIFICATION);
            return null;
        }).when(workflowService).apply(eq(entity), any(), any());

        assertThatThrownBy(() -> service.update(5L, request("SO001", null), null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("完成态状态必须通过专用状态接口变更");

        verify(workflowService, never()).saveUpdated(any(), any());
    }

    /** 资源版本前置条件（P1-2）：客户端带来的版本与实体 @Version 不一致时必须 412 且不落库。 */
    @Test
    void update_shouldRejectStaleVersionWith412() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);
        entity.setVersion(3L);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));

        assertThatThrownBy(() -> service.update(5L, request("SO001", null), 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("销售订单版本已变更")
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.PRECONDITION_FAILED));

        verify(workflowService, never()).saveUpdated(any(), any());
    }

    @Test
    void updateAndComplete_shouldBypassFinalStatusGuardForDeliveryVerification() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.DELIVERY_VERIFICATION);
        SalesOrderItem item = new SalesOrderItem();
        item.setAmount(new BigDecimal("12000.00"));
        entity.setItems(new ArrayList<>(List.of(item)));
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));
        when(repository.findForUpdateByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));
        when(mutationGuardService.allowsProtectedUpdate(eq(entity), any())).thenReturn(true);
        when(workflowService.saveUpdated(eq(entity), any())).thenReturn(entity);
        var chargeReq = new com.leo.erp.common.charge.api.DocumentChargeItemRequest(
                null, "卸车费", null, new BigDecimal("600.00"), "元", null);
        var chargeResp = new com.leo.erp.common.charge.api.DocumentChargeItemResponse(
                3L, 1, "卸车费", null, new BigDecimal("600.00"), "元", null);
        when(documentChargeItemService.list("sales-order", 5L)).thenReturn(List.of(chargeResp));
        when(documentChargeItemService.sumAmount(List.of(chargeResp))).thenReturn(new BigDecimal("600.00"));
        SalesOrderResponse completed = mock(SalesOrderResponse.class);
        when(workflowService.completeSalesOrder(entity)).thenReturn(completed);

        SalesOrderRequest deliveryReq = new SalesOrderRequest(
                "SO001", null, null, "CUST001", 10L, "客户A", 20L, "项目A", null, null,
                LocalDate.of(2026, 8, 1), "销售员A", StatusConstants.DELIVERY_VERIFICATION, null,
                List.of(), List.of(chargeReq), false);

        SalesOrderResponse result = service.updateAndComplete(5L, deliveryReq);

        assertThat(result).isSameAs(completed);
        assertThat(entity.getTotalAmount()).isEqualByComparingTo("12600.00");
        verify(documentChargeItemService).sync("sales-order", 5L, List.of(chargeReq));
        verify(workflowService).saveUpdated(eq(entity), any());
        verify(workflowService).completeSalesOrder(entity);
    }

    @Test
    void updateAndComplete_shouldRejectStatusChangeOutsideSpecializedOperation() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.AUDITED);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));

        assertThatThrownBy(
                () -> service.updateAndComplete(5L, request("SO001", StatusConstants.DELIVERY_VERIFICATION)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("销售订单状态只能通过审核、反审核或完成销售操作变更");
    }

    @Test
    void updateStatus_shouldRejectBlankStatus() {
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));

        assertThatThrownBy(() -> service.updateStatus(5L, " "))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("状态不能为空");

        verify(workflowService, never()).saveStatus(any());
        verify(workflowService, never()).publishStatusChanged(any(), anyString(), anyString());
    }

    @Test
    void updateStatus_shouldRejectTransitionOutsideTable() {
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));

        assertThatThrownBy(() -> service.updateStatus(5L, StatusConstants.SALES_COMPLETED))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能从「草稿」变更为「完成销售」");

        verify(mutationGuardService, never()).assertStatusTransitionAllowed(any(), anyString(), anyString());
        verify(workflowService, never()).saveStatus(any());
    }

    @Test
    void updateStatus_shouldGuardThenSaveThenPublishInOrder() {
        loginAs(1L);
        SalesOrder entity = entity(1L, StatusConstants.DRAFT);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(Optional.of(entity));
        when(workflowService.saveStatus(entity)).thenReturn(entity);
        SalesOrderResponse response = mock(SalesOrderResponse.class);
        when(response.status()).thenReturn(StatusConstants.AUDITED);
        when(queryService.toDetailResponse(entity)).thenReturn(response);

        service.updateStatus(5L, StatusConstants.AUDITED);

        InOrder inOrder = inOrder(mutationGuardService, workflowService);
        inOrder.verify(mutationGuardService)
                .assertStatusTransitionAllowed(entity, StatusConstants.DRAFT, StatusConstants.AUDITED);
        inOrder.verify(workflowService).saveStatus(entity);
        inOrder.verify(workflowService).publishStatusChanged(entity, StatusConstants.DRAFT, StatusConstants.AUDITED);
    }

    /**
     * 写路径接线回归: 创建与修改都必须经过项目采购范围守卫。
     *
     * <p>守卫本身的行为见 {@link SalesOrderProjectScopeGuardTest}；这里只锁「有没有接上」——
     * 漏接一次, BLOCK 档就形同虚设, 而这类遗漏不会有任何编译或测试信号。
     * 直接调用两个校验方法而不是跑完整 create/update: 完整路径里还有单号签发、审计、
     * 乐观锁重试等与本结论无关的前置条件, 打桩越多越容易把这条断言写成「测桩」。</p>
     */
    @Test
    void validateCreate_delegatesProjectScopeGuard() {
        when(repository.existsByOrderNoAndDeletedFlagFalse(any())).thenReturn(false);
        SalesOrderRequest request = request("SO001", StatusConstants.DRAFT);

        service.validateCreate(request);

        verify(mutationGuardService).assertProjectScopeAllowed(request);
    }

    @Test
    void validateUpdate_delegatesProjectScopeGuard() {
        loginAs(7L);
        SalesOrder entity = entity(7L, StatusConstants.DRAFT);
        SalesOrderRequest request = request("SO001", StatusConstants.DRAFT);

        service.validateUpdate(entity, request);

        verify(mutationGuardService).assertProjectScopeAllowed(request);
    }
}
