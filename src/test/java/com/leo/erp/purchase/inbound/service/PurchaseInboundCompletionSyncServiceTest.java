package com.leo.erp.purchase.inbound.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.purchase.api.PurchaseOrderSalesAllocation;
import com.leo.erp.purchase.api.PurchaseOrderSalesAllocationQuery;
import com.leo.erp.purchase.api.PurchaseSupplierLedgerLock;
import com.leo.erp.purchase.inbound.domain.entity.PurchaseInbound;
import com.leo.erp.purchase.inbound.domain.entity.PurchaseInboundItem;
import com.leo.erp.purchase.order.audit.PurchaseOrderAuditPublisher;
import com.leo.erp.purchase.order.domain.entity.PurchaseOrder;
import com.leo.erp.purchase.order.domain.entity.PurchaseOrderItem;
import com.leo.erp.purchase.order.service.PurchaseOrderDirectSalesCapacityGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 采购入库完成度同步测试：完成采购仅按累计有效入库件数判定，
 * 不再要求历史入库单全部为「完成入库」，草稿不计入。
 */
@ExtendWith(MockitoExtension.class)
class PurchaseInboundCompletionSyncServiceTest {

    @Mock
    private PurchaseInboundSourceValidator sourceValidator;

    @Mock
    private PurchaseInboundItemQueryService purchaseInboundItemQueryService;

    @Mock
    private PurchaseSupplierLedgerLock supplierLedgerLock;

    @Mock
    private PurchaseOrderSalesAllocationQuery purchaseOrderSalesAllocationQuery;

    @Mock
    private PurchaseOrderAuditPublisher purchaseOrderAuditPublisher;

    private PurchaseInboundCompletionSyncService service;

    @BeforeEach
    void setUp() {
        // 直接销售占用校验与订单「完成采购」(PURCHASE_COMPLETED) 共用同一不变式, 由独立守卫承载。
        PurchaseOrderDirectSalesCapacityGuard directSalesCapacityGuard =
                new PurchaseOrderDirectSalesCapacityGuard(
                        purchaseOrderSalesAllocationQuery,
                        purchaseInboundItemQueryService
                );
        service = new PurchaseInboundCompletionSyncService(
                sourceValidator,
                purchaseInboundItemQueryService,
                supplierLedgerLock,
                directSalesCapacityGuard,
                purchaseOrderAuditPublisher
        );
    }

    private PurchaseInboundItem inboundItem(Long sourceItemId, Integer quantity) {
        PurchaseInboundItem item = new PurchaseInboundItem();
        item.setSourcePurchaseOrderItemId(sourceItemId);
        item.setQuantity(quantity);
        return item;
    }

    private PurchaseInboundItem inboundItemWithWeigh(Long sourceItemId, Integer quantity, String weighWeightTon) {
        PurchaseInboundItem item = inboundItem(sourceItemId, quantity);
        item.setWeighWeightTon(new java.math.BigDecimal(weighWeightTon));
        return item;
    }

    private PurchaseInbound inbound(Long id, String status, List<PurchaseInboundItem> items) {
        PurchaseInbound inbound = new PurchaseInbound();
        inbound.setId(id);
        inbound.setStatus(status);
        inbound.setItems(new ArrayList<>(items));
        return inbound;
    }

    private PurchaseOrderItem orderItem(Long id, Integer quantity, PurchaseOrder order) {
        PurchaseOrderItem item = new PurchaseOrderItem();
        item.setId(id);
        item.setQuantity(quantity);
        item.setPurchaseOrder(order);
        return item;
    }

    private PurchaseOrder purchaseOrder(Long id, String status, Long companyId, Long supplierId,
                                        List<PurchaseOrderItem> items) {
        PurchaseOrder order = new PurchaseOrder();
        order.setId(id);
        order.setStatus(status);
        order.setSettlementCompanyId(companyId);
        order.setSupplierId(supplierId);
        order.setItems(new ArrayList<>(items));
        return order;
    }

    private void stubEffectiveReceived(List<Long> sourceItemIds, Map<Long, Long> effectiveQuantityByItemId) {
        when(purchaseInboundItemQueryService.summarizeEffectiveQuantityBySourcePurchaseOrderItemIds(sourceItemIds))
                .thenReturn(effectiveQuantityByItemId);
    }

    private void stubEffectiveReceivedExcludingInbound(List<Long> sourceItemIds,
                                                       Long excludedInboundId,
                                                       Map<Long, Long> effectiveQuantityByItemId) {
        when(purchaseInboundItemQueryService
                .summarizeEffectiveQuantityBySourcePurchaseOrderItemIdsExcludingInbound(
                        sourceItemIds, excludedInboundId))
                .thenReturn(effectiveQuantityByItemId);
    }

    // ---------- shouldCompleteInbound：当前单是否置完成入库 ----------

    @Test
    void shouldCompleteInbound_shouldReturnFalseWhenStatusNotAudited() {
        assertThat(service.shouldCompleteInbound(
                inbound(1L, StatusConstants.DRAFT, List.of(inboundItem(1L, 10))))).isFalse();
    }

    @Test
    void shouldCompleteInbound_shouldReturnFalseWhenNoSourceItemIds() {
        assertThat(service.shouldCompleteInbound(
                inbound(1L, StatusConstants.AUDITED, List.of(inboundItem(null, 10))))).isFalse();
    }

    @Test
    void shouldCompleteInbound_shouldReturnFalseWhenSourceMapEmpty() {
        PurchaseInbound inbound = inbound(1L, StatusConstants.AUDITED, List.of(inboundItem(1L, 10)));
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of());

        assertThat(service.shouldCompleteInbound(inbound)).isFalse();
    }

    @Test
    void shouldCompleteInbound_shouldReturnFalseWhenSourceItemMissing() {
        PurchaseInbound inbound = inbound(1L, StatusConstants.AUDITED,
                List.of(inboundItem(1L, 10), inboundItem(2L, 5)));
        PurchaseOrderItem sourceItem = orderItem(1L, 10, null);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L, 2L))).thenReturn(Map.of(1L, sourceItem));

        assertThat(service.shouldCompleteInbound(inbound)).isFalse();
    }

    @Test
    void shouldCompleteInbound_shouldReturnTrueWhenEffectiveReceivedReachesOrderedQuantity() {
        PurchaseInbound inbound = inbound(1L, StatusConstants.AUDITED, List.of(inboundItem(1L, 6)));
        PurchaseOrderItem sourceItem = orderItem(1L, 10, null);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        // DB 中其它已审核入库单累计 4 件（本单按 id 排除，内存 6 件另计）。
        stubEffectiveReceivedExcludingInbound(List.of(1L), 1L, Map.of(1L, 4L));

        assertThat(service.shouldCompleteInbound(inbound)).isTrue();
    }

    @Test
    void shouldCompleteInbound_shouldReturnFalseWhenUnderReceived() {
        PurchaseInbound inbound = inbound(1L, StatusConstants.AUDITED, List.of(inboundItem(1L, 6)));
        PurchaseOrderItem sourceItem = orderItem(1L, 10, null);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        stubEffectiveReceivedExcludingInbound(List.of(1L), 1L, Map.of(1L, 3L));

        assertThat(service.shouldCompleteInbound(inbound)).isFalse();
    }

    @Test
    void shouldCompleteInbound_shouldTreatNullQuantityAsZero() {
        PurchaseInbound inbound = inbound(1L, StatusConstants.AUDITED, List.of(inboundItem(1L, null)));
        PurchaseOrderItem sourceItem = orderItem(1L, 10, null);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        stubEffectiveReceivedExcludingInbound(List.of(1L), 1L, Map.of(1L, 10L));

        assertThat(service.shouldCompleteInbound(inbound)).isTrue();
    }

    /**
     * 订货 100 / 草稿兄弟单 50 / 本单已审核 50：草稿不参与有效累计，本单不得判「完成入库」。
     * 旧口径（DAO 不过滤状态 + 内存数量）会得到 100 并把本单误置为完成入库。
     */
    @Test
    void shouldCompleteInbound_shouldIgnoreDraftSiblingWhenDecidingInboundCompletion() {
        PurchaseInbound inbound = inbound(2L, StatusConstants.AUDITED, List.of(inboundItem(1L, 50)));
        PurchaseOrderItem sourceItem = orderItem(1L, 100, null);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        // 有效状态白名单过滤后 DB 累计为 0（草稿兄弟单 50 被排除；本单按 id 排除后在内存计入 50）。
        stubEffectiveReceivedExcludingInbound(List.of(1L), 2L, Map.of());

        assertThat(service.shouldCompleteInbound(inbound)).isFalse();
    }

    // ---------- synchronizeSourcePurchaseOrders：订单「完成采购」判定 ----------

    @Test
    void synchronizeSourcePurchaseOrders_shouldDoNothingWhenNoSourceIds() {
        PurchaseInbound inbound = inbound(1L, StatusConstants.AUDITED, List.of(inboundItem(null, 10)));

        service.synchronizeSourcePurchaseOrders(inbound, true);

        verify(sourceValidator, never()).loadSourcePurchaseOrderItemMap(any());
    }

    @Test
    void synchronizeSourcePurchaseOrders_shouldCompletePurchaseOrder() {
        PurchaseInbound trigger = inbound(1L, StatusConstants.AUDITED, List.of(inboundItem(1L, 10)));
        PurchaseOrder order = purchaseOrder(500L, StatusConstants.AUDITED, 10L, 20L, new ArrayList<>());
        PurchaseOrderItem sourceItem = orderItem(1L, 10, order);
        order.getItems().add(sourceItem);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        stubEffectiveReceived(List.of(1L), Map.of(1L, 10L));
        when(purchaseOrderSalesAllocationQuery.summarizeByPurchaseOrderItemIds(List.of(1L)))
                .thenReturn(List.of());

        service.synchronizeSourcePurchaseOrders(trigger, false);

        assertThat(order.getStatus()).isEqualTo(StatusConstants.PURCHASE_COMPLETED);
        verify(supplierLedgerLock).lock(10L, 20L);
        verify(purchaseOrderAuditPublisher).publish(order, "PURCHASE_ORDER_COMPLETED", "完成采购",
                "采购订单状态 " + StatusConstants.AUDITED + " -> " + StatusConstants.PURCHASE_COMPLETED);
    }

    /**
     * 强制结单的订单由人工终结: 剩余量已作废, 入库审核/反审核都不得改写其状态,
     * 也不得重复发完成采购审计事件(否则撤销入库会把强制结单悄悄回退成已审核)。
     */
    @Test
    void synchronizeSourcePurchaseOrders_shouldSkipForceClosedOrder() {
        PurchaseInbound trigger = inbound(1L, StatusConstants.AUDITED, List.of(inboundItem(1L, 10)));
        PurchaseOrder order = purchaseOrder(500L, StatusConstants.PURCHASE_COMPLETED, 10L, 20L, new ArrayList<>());
        order.setForceClosed(true);
        order.setForceCloseReason("剩余 1 件报废");
        PurchaseOrderItem sourceItem = orderItem(1L, 10, order);
        order.getItems().add(sourceItem);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));

        // allowReopen = true: 未收满时若无强制结单跳过, 该单会被回退为已审核
        service.synchronizeSourcePurchaseOrders(trigger, true);

        assertThat(order.getStatus()).isEqualTo(StatusConstants.PURCHASE_COMPLETED);
        assertThat(order.isForceClosed()).isTrue();
        verify(supplierLedgerLock, never()).lock(any(), any());
        verify(purchaseOrderAuditPublisher, never()).publish(any(), any(), any(), any());
    }

    /** 两张「已审核」部分入库单累计等于订单量即可完成采购，历史部分单无需是完成入库。 */    @Test
    void synchronizeSourcePurchaseOrders_shouldCompleteWhenPartialAuditedInboundsSumToOrdered() {
        PurchaseInbound trigger = inbound(2L, StatusConstants.AUDITED, List.of(inboundItem(1L, 5)));
        PurchaseOrder order = purchaseOrder(500L, StatusConstants.AUDITED, 10L, 20L, new ArrayList<>());
        PurchaseOrderItem sourceItem = orderItem(1L, 10, order);
        order.getItems().add(sourceItem);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        stubEffectiveReceived(List.of(1L), Map.of(1L, 10L));
        when(purchaseOrderSalesAllocationQuery.summarizeByPurchaseOrderItemIds(List.of(1L)))
                .thenReturn(List.of());

        service.synchronizeSourcePurchaseOrders(trigger, false);

        assertThat(order.getStatus()).isEqualTo(StatusConstants.PURCHASE_COMPLETED);
    }

    /** 过磅类别：完成度按件数口径判定，磅差（过磅重量）不影响是否完成采购。 */
    @Test
    void synchronizeSourcePurchaseOrders_shouldDecideCompletionByQuantityNotWeighDifference() {
        PurchaseInbound trigger = inbound(2L, StatusConstants.AUDITED,
                List.of(inboundItemWithWeigh(1L, 10, "9.800")));
        PurchaseOrder order = purchaseOrder(500L, StatusConstants.AUDITED, 10L, 20L, new ArrayList<>());
        PurchaseOrderItem sourceItem = orderItem(1L, 10, order);
        order.getItems().add(sourceItem);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        stubEffectiveReceived(List.of(1L), Map.of(1L, 10L));
        when(purchaseOrderSalesAllocationQuery.summarizeByPurchaseOrderItemIds(List.of(1L)))
                .thenReturn(List.of());

        service.synchronizeSourcePurchaseOrders(trigger, false);

        assertThat(order.getStatus()).isEqualTo(StatusConstants.PURCHASE_COMPLETED);
    }

    /** 只入一部分（有效入库累计仍小于订单量）时不得完成采购。 */
    @Test
    void synchronizeSourcePurchaseOrders_shouldNotCompleteWhenPartiallyReceived() {
        PurchaseInbound trigger = inbound(2L, StatusConstants.AUDITED, List.of(inboundItem(1L, 5)));
        PurchaseOrder order = purchaseOrder(500L, StatusConstants.AUDITED, 10L, 20L, new ArrayList<>());
        PurchaseOrderItem sourceItem = orderItem(1L, 10, order);
        order.getItems().add(sourceItem);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        stubEffectiveReceived(List.of(1L), Map.of(1L, 5L));

        service.synchronizeSourcePurchaseOrders(trigger, false);

        assertThat(order.getStatus()).isEqualTo(StatusConstants.AUDITED);
        verify(purchaseOrderAuditPublisher, never()).publish(any(), any(), any(), any());
    }

    /** 草稿不计入有效入库，因此有效累计为 0 时不完成采购。 */
    @Test
    void synchronizeSourcePurchaseOrders_shouldIgnoreDraftInboundsWhenCompleting() {
        PurchaseInbound trigger = inbound(2L, StatusConstants.DRAFT, List.of(inboundItem(1L, 10)));
        PurchaseOrder order = purchaseOrder(500L, StatusConstants.AUDITED, 10L, 20L, new ArrayList<>());
        PurchaseOrderItem sourceItem = orderItem(1L, 10, order);
        order.getItems().add(sourceItem);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        stubEffectiveReceived(List.of(1L), Map.of());

        service.synchronizeSourcePurchaseOrders(trigger, false);

        assertThat(order.getStatus()).isEqualTo(StatusConstants.AUDITED);
        verify(purchaseOrderAuditPublisher, never()).publish(any(), any(), any(), any());
    }

    @Test
    void synchronizeSourcePurchaseOrders_shouldSkipNonAuditedOrder() {
        PurchaseInbound trigger = inbound(1L, StatusConstants.AUDITED, List.of(inboundItem(1L, 10)));
        PurchaseOrder order = purchaseOrder(500L, StatusConstants.DRAFT, 10L, 20L, new ArrayList<>());
        PurchaseOrderItem sourceItem = orderItem(1L, 10, order);
        order.getItems().add(sourceItem);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));

        service.synchronizeSourcePurchaseOrders(trigger, true);

        verify(purchaseInboundItemQueryService, never())
                .summarizeEffectiveQuantityBySourcePurchaseOrderItemIds(any());
        verify(purchaseOrderAuditPublisher, never()).publish(any(), any(), any(), any());
    }

    @Test
    void synchronizeSourcePurchaseOrders_shouldReopenCompletedOrderWhenNotFullyReceived() {
        PurchaseInbound trigger = inbound(1L, StatusConstants.AUDITED, List.of(inboundItem(1L, 10)));
        PurchaseOrder order = purchaseOrder(500L, StatusConstants.PURCHASE_COMPLETED, 10L, 20L, new ArrayList<>());
        PurchaseOrderItem sourceItem = orderItem(1L, 10, order);
        order.getItems().add(sourceItem);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        stubEffectiveReceived(List.of(1L), Map.of(1L, 10L));

        service.synchronizeSourcePurchaseOrders(trigger, true);

        // 累计有效入库仍等于订单量，不应被错误回退。
        assertThat(order.getStatus()).isEqualTo(StatusConstants.PURCHASE_COMPLETED);

        stubEffectiveReceived(List.of(1L), Map.of(1L, 5L));
        service.synchronizeSourcePurchaseOrders(trigger, true);

        assertThat(order.getStatus()).isEqualTo(StatusConstants.AUDITED);
        verify(purchaseOrderAuditPublisher).publish(order, "PURCHASE_ORDER_REOPENED", "退回已审核",
                "采购订单状态 " + StatusConstants.PURCHASE_COMPLETED + " -> " + StatusConstants.AUDITED);
    }

    @Test
    void synchronizeSourcePurchaseOrders_shouldRejectLegacyDirectSalesExceedingInbound() {
        PurchaseInbound trigger = inbound(1L, StatusConstants.AUDITED, List.of(inboundItem(1L, 10)));
        PurchaseOrder order = purchaseOrder(500L, StatusConstants.AUDITED, 10L, 20L, new ArrayList<>());
        PurchaseOrderItem sourceItem = orderItem(1L, 10, order);
        order.getItems().add(sourceItem);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        stubEffectiveReceived(List.of(1L), Map.of(1L, 10L));
        when(purchaseOrderSalesAllocationQuery.summarizeByPurchaseOrderItemIds(List.of(1L)))
                .thenReturn(List.of(new PurchaseOrderSalesAllocation(1L, 15L)));

        assertThatThrownBy(() -> service.synchronizeSourcePurchaseOrders(trigger, false))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("历史直连销售数量超过最终入库量");

        verify(purchaseOrderAuditPublisher, never()).publish(any(), any(), any(), any());
    }

    @Test
    void synchronizeSourcePurchaseOrders_shouldRejectWhenSupplierIdentityMissing() {
        PurchaseInbound trigger = inbound(1L, StatusConstants.AUDITED, List.of(inboundItem(1L, 10)));
        PurchaseOrder order = purchaseOrder(500L, StatusConstants.AUDITED, null, 20L, new ArrayList<>());
        PurchaseOrderItem sourceItem = orderItem(1L, 10, order);
        order.getItems().add(sourceItem);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        stubEffectiveReceived(List.of(1L), Map.of(1L, 10L));
        when(purchaseOrderSalesAllocationQuery.summarizeByPurchaseOrderItemIds(List.of(1L)))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.synchronizeSourcePurchaseOrders(trigger, false))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("采购订单缺少供应商或结算主体身份");
    }

    @Test
    void synchronizeSourcePurchaseOrders_shouldLockSupplierLedgerOnPartialInboundAudit() {
        PurchaseInbound partialAudited = inbound(2L, StatusConstants.AUDITED, List.of(inboundItem(1L, 5)));
        PurchaseOrder order = purchaseOrder(500L, StatusConstants.AUDITED, 10L, 20L, new ArrayList<>());
        PurchaseOrderItem sourceItem = orderItem(1L, 10, order);
        order.getItems().add(sourceItem);
        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(1L))).thenReturn(Map.of(1L, sourceItem));
        stubEffectiveReceived(List.of(1L), Map.of(1L, 5L));

        service.synchronizeSourcePurchaseOrders(partialAudited, false);

        assertThat(order.getStatus()).isEqualTo(StatusConstants.AUDITED);
        verify(supplierLedgerLock).lock(10L, 20L);
    }

    @Test
    void synchronizeSourcePurchaseOrders_shouldDowngradeSiblingCompletedInboundOnSplitInboundUnaudit() {
        PurchaseInbound unaudited = inbound(1L, StatusConstants.DRAFT, List.of(inboundItem(100L, 5)));
        PurchaseInbound sibling = inbound(2L, StatusConstants.INBOUND_COMPLETED, new ArrayList<>());
        PurchaseInboundItem siblingItem = inboundItem(100L, 5);
        siblingItem.setPurchaseInbound(sibling);
        sibling.getItems().add(siblingItem);

        PurchaseOrder order = purchaseOrder(500L, StatusConstants.PURCHASE_COMPLETED, 10L, 20L, new ArrayList<>());
        PurchaseOrderItem sourceItem = orderItem(100L, 10, order);
        order.getItems().add(sourceItem);

        when(sourceValidator.loadSourcePurchaseOrderItemMap(List.of(100L))).thenReturn(Map.of(100L, sourceItem));
        // 反审核后仅剩兄弟单 5 件有效入库（订货 10 件）
        stubEffectiveReceived(List.of(100L), Map.of(100L, 5L));
        when(purchaseInboundItemQueryService.findAllActiveBySourcePurchaseOrderItemIds(List.of(100L)))
                .thenReturn(List.of(siblingItem));

        service.synchronizeSourcePurchaseOrders(unaudited, true);

        assertThat(order.getStatus()).isEqualTo(StatusConstants.AUDITED);
        assertThat(sibling.getStatus()).isEqualTo(StatusConstants.AUDITED);
        verify(supplierLedgerLock).lock(10L, 20L);
    }
}
