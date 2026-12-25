package com.leo.erp.purchase.inbound.service;

import com.leo.erp.common.charge.api.DocumentChargeItemResponse;
import com.leo.erp.common.charge.service.DocumentChargeItemService;
import com.leo.erp.common.support.ModuleKeys;
import com.leo.erp.purchase.inbound.repository.PurchaseInboundItemRepository;
import com.leo.erp.purchase.order.domain.entity.PurchaseOrder;
import com.leo.erp.purchase.order.domain.entity.PurchaseOrderItem;
import com.leo.erp.purchase.order.repository.PurchaseOrderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PurchaseInboundWeightWriteBackService 过磅重量回写回归测试：
 * 重算采购订单合计金额时必须保留并叠加采购订单的附加费用，不得把附加费用清零。
 */
@ExtendWith(MockitoExtension.class)
class PurchaseInboundWeightWriteBackServiceTest {

    @Mock
    private PurchaseInboundItemRepository purchaseInboundItemRepository;

    @Mock
    private PurchaseOrderRepository purchaseOrderRepository;

    @Mock
    private PurchaseInboundSourceValidator sourceValidator;

    @Mock
    private DocumentChargeItemService documentChargeItemService;

    @InjectMocks
    private PurchaseInboundWeightWriteBackService service;

    @Test
    void writeBackPurchaseOrderWeights_shouldPreservePurchaseOrderChargeTotalInTotalAmount() {
        PurchaseOrder order = new PurchaseOrder();
        order.setId(100L);
        PurchaseOrderItem orderItem = new PurchaseOrderItem();
        orderItem.setId(101L);
        orderItem.setPurchaseOrder(order);
        orderItem.setWeightTon(new BigDecimal("10.00000000"));
        orderItem.setAmount(new BigDecimal("40000.00"));
        order.getItems().add(orderItem);

        when(purchaseInboundItemRepository.summarizeEffectiveWeightBySourcePurchaseOrderItemIdsExcludingInbound(
                eq(List.of(101L)), eq(200L), any())).thenReturn(List.of());
        when(purchaseOrderRepository.findByIdInAndDeletedFlagFalse(List.of(100L))).thenReturn(List.of(order));
        List<DocumentChargeItemResponse> charges = List.of(
                new DocumentChargeItemResponse(1L, 1, "吊装费", null, new BigDecimal("500.00"), "元", null));
        when(documentChargeItemService.list(ModuleKeys.PURCHASE_ORDER, 100L)).thenReturn(charges);
        when(documentChargeItemService.sumAmount(charges)).thenReturn(new BigDecimal("500.00"));

        service.writeBackPurchaseOrderWeights(
                List.of(101L),
                200L,
                Map.of(101L, new PurchaseInboundWeightWriteBackService.SourceWeighAccumulator(
                        10, new BigDecimal("9.85000000"))),
                Map.of(101L, orderItem));

        assertThat(orderItem.getActualWeightTon()).isEqualByComparingTo("9.85000000");
        assertThat(order.getTotalWeight()).isEqualByComparingTo("10.00000000");
        assertThat(order.getTotalAmount()).isEqualByComparingTo("40500.00");
        verify(purchaseOrderRepository).saveAll(any());
    }
}
