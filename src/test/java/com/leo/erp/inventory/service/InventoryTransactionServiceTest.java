package com.leo.erp.inventory.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.inventory.api.InventorySourceDocumentType;
import com.leo.erp.inventory.api.InventoryTransactionInput;
import com.leo.erp.inventory.api.InventoryTransactionType;
import com.leo.erp.inventory.domain.entity.InventoryTransaction;
import com.leo.erp.inventory.repository.InventoryBalanceSnapshotRepository;
import com.leo.erp.inventory.repository.InventoryTransactionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * InventoryTransactionService 核心行为测试：幂等、移动加权平均成本、来源单价兜底、软删。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InventoryTransactionServiceTest {

    @Mock
    private InventoryTransactionRepository repository;

    @Mock
    private SnowflakeIdGenerator idGenerator;

    @Mock
    private InventoryTransactionLockService lockService;

    @Mock
    private InventoryBalanceReader balanceReader;

    @Mock
    private InventoryBalanceSnapshotRepository snapshotRepository;

    @InjectMocks
    private InventoryTransactionService service;

    private InventoryTransactionInput input(InventoryTransactionInput.Line... lines) {
        return new InventoryTransactionInput(
                InventorySourceDocumentType.PURCHASE_INBOUND.name(),
                5L,
                "PI001",
                LocalDate.of(2026, 9, 1),
                7L,
                "库房A",
                List.of(lines)
        );
    }

    private InventoryTransactionInput.Line line(Long sourceItemId, int quantity, String sourceUnitPrice) {
        return new InventoryTransactionInput.Line(
                sourceItemId, 100L, "M001", 3L, "库房B", "B001",
                quantity, "件", new BigDecimal(sourceUnitPrice));
    }

    @Test
    void recordPurchaseIn_shouldSkipWhenActiveTransactionExists() {
        when(repository.existsBySourceDocumentTypeAndSourceItemIdAndTransactionTypeAndDeletedFlagFalse(
                "PURCHASE_INBOUND", 11L, "PURCHASE_IN")).thenReturn(true);

        service.recordPurchaseIn(input(line(11L, 5, "4000")));

        verify(repository, never()).save(any());
    }

    @Test
    void recordPurchaseIn_shouldUseSourcePriceAndPositiveAmount() {
        when(idGenerator.nextId()).thenReturn(1000L);
        when(repository.existsBySourceDocumentTypeAndSourceItemIdAndTransactionTypeAndDeletedFlagFalse(
                eq("PURCHASE_INBOUND"), eq(11L), eq("PURCHASE_IN"))).thenReturn(false);

        service.recordPurchaseIn(input(line(11L, 5, "4000")));

        InventoryTransaction saved = captureSaved();
        assertThat(saved.getTransactionNo()).isEqualTo("1000");
        assertThat(saved.getTransactionType()).isEqualTo("PURCHASE_IN");
        assertThat(saved.getDirection()).isEqualTo((short) 1);
        assertThat(saved.getUnitCost()).isEqualByComparingTo("4000.00");
        assertThat(saved.getAmount()).isEqualByComparingTo("20000.00");
        assertThat(saved.getWarehouseId()).isEqualTo(3L);
        verify(repository).flush();
        verify(snapshotRepository).applyDelta(
                eq(100L), eq(3L), eq("M001"), eq("库房B"), eq("B001"), eq(5),
                argThat(value -> value.compareTo(new BigDecimal("20000.00")) == 0));
    }

    @Test
    void recordSalesOut_shouldUseMovingAverageCost() {
        when(idGenerator.nextId()).thenReturn(2000L);
        when(balanceReader.currentBalance(100L, 3L))
                .thenReturn(new InventoryBalanceTotals(10L, new BigDecimal("30000.00")));

        service.recordSalesOut(input(line(11L, 4, "5000")));

        InventoryTransaction saved = captureSaved();
        assertThat(saved.getTransactionType()).isEqualTo("SALES_OUT");
        assertThat(saved.getDirection()).isEqualTo((short) -1);
        assertThat(saved.getUnitCost()).isEqualByComparingTo("3000.00");
        assertThat(saved.getAmount()).isEqualByComparingTo("-12000.00");
        verify(lockService).lockAll(List.of(new InventoryTransactionLockService.Dimension(100L, 3L)));
        verify(snapshotRepository).applyDelta(
                eq(100L), eq(3L), eq("M001"), eq("库房B"), eq("B001"), eq(-4),
                argThat(value -> value.compareTo(new BigDecimal("-12000.00")) == 0));
    }

    @Test
    void recordSalesOut_shouldAbsorbRoundingResidualWhenClearingDimension() {
        when(idGenerator.nextId()).thenReturn(2100L);
        when(balanceReader.currentBalance(100L, 3L))
                .thenReturn(new InventoryBalanceTotals(4L, new BigDecimal("40.01")));

        service.recordSalesOut(input(line(11L, 4, "5000")));

        InventoryTransaction saved = captureSaved();
        assertThat(saved.getUnitCost()).isEqualByComparingTo("10.00");
        assertThat(saved.getAmount()).isEqualByComparingTo("-40.01");
        verify(snapshotRepository).applyDelta(
                eq(100L), eq(3L), eq("M001"), eq("库房B"), eq("B001"), eq(-4),
                argThat(value -> value.compareTo(new BigDecimal("-40.01")) == 0));
    }

    @Test
    void recordSalesOut_shouldKeepRoundedAmountWhenPartial() {
        when(idGenerator.nextId()).thenReturn(2101L);
        when(balanceReader.currentBalance(100L, 3L))
                .thenReturn(new InventoryBalanceTotals(4L, new BigDecimal("40.01")));

        service.recordSalesOut(input(line(11L, 3, "5000")));

        InventoryTransaction saved = captureSaved();
        assertThat(saved.getUnitCost()).isEqualByComparingTo("10.00");
        assertThat(saved.getAmount()).isEqualByComparingTo("-30.00");
    }

    @Test
    void recordSalesOut_shouldFallbackToSourcePriceWhenNoStockDuringBackfill() {
        when(idGenerator.nextId()).thenReturn(2001L);
        when(balanceReader.currentBalance(100L, 3L)).thenReturn(InventoryBalanceTotals.EMPTY);

        // 期初回填豁免可用量校验：历史单据存在「出库早于入库」，无存量时按来源单价兜底
        service.recordBackfill(input(line(11L, 3, "5000")), InventoryTransactionType.SALES_OUT);

        InventoryTransaction saved = captureSaved();
        assertThat(saved.getUnitCost()).isEqualByComparingTo("5000.00");
        assertThat(saved.getAmount()).isEqualByComparingTo("-15000.00");
    }

    @Test
    void recordSalesOut_shouldRejectWhenAvailableQuantityInsufficient() {
        when(balanceReader.currentBalance(100L, 3L))
                .thenReturn(new InventoryBalanceTotals(4L, new BigDecimal("12000.00")));

        assertThatThrownBy(() -> service.recordSalesOut(input(line(11L, 5, "5000"))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("库存不足，无法出库")
                .hasMessageContaining("可用 4 件")
                .hasMessageContaining("本次需出库 5 件");

        verify(repository, never()).save(any());
        verify(snapshotRepository, never()).applyDelta(
                any(), any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void recordSalesOut_shouldAllowClearingDimensionExactly() {
        when(idGenerator.nextId()).thenReturn(2002L);
        when(balanceReader.currentBalance(100L, 3L))
                .thenReturn(new InventoryBalanceTotals(5L, new BigDecimal("15000.00")));

        service.recordSalesOut(input(line(11L, 5, "5000")));

        InventoryTransaction saved = captureSaved();
        assertThat(saved.getQuantity()).isEqualTo(5);
        assertThat(saved.getAmount()).isEqualByComparingTo("-15000.00");
    }

    @Test
    void recordBackfill_shouldBypassAvailabilityCheck() {
        when(idGenerator.nextId()).thenReturn(2010L);
        when(balanceReader.currentBalance(100L, 3L))
                .thenReturn(new InventoryBalanceTotals(1L, new BigDecimal("3000.00")));

        // 可用仅 1 件仍补记 4 件出库：回填只补历史事实，不做可用量拦截
        service.recordBackfill(input(line(11L, 4, "5000")), InventoryTransactionType.SALES_OUT);

        InventoryTransaction saved = captureSaved();
        assertThat(saved.getQuantity()).isEqualTo(4);
    }

    @Test
    void recordSalesReturnIn_shouldUseMovingAverageCost() {
        when(idGenerator.nextId()).thenReturn(3000L);
        when(balanceReader.currentBalance(100L, 3L))
                .thenReturn(new InventoryBalanceTotals(10L, new BigDecimal("30000.00")));

        service.recordSalesReturnIn(input(line(11L, 2, "5000")));

        InventoryTransaction saved = captureSaved();
        assertThat(saved.getTransactionType()).isEqualTo("SALES_RETURN_IN");
        assertThat(saved.getDirection()).isEqualTo((short) 1);
        assertThat(saved.getUnitCost()).isEqualByComparingTo("3000.00");
        assertThat(saved.getAmount()).isEqualByComparingTo("6000.00");
        verify(snapshotRepository).applyDelta(
                eq(100L), eq(3L), eq("M001"), eq("库房B"), eq("B001"), eq(2),
                argThat(value -> value.compareTo(new BigDecimal("6000.00")) == 0));
    }

    @Test
    void record_shouldFallbackWarehouseToHeaderWhenLineMissing() {
        when(idGenerator.nextId()).thenReturn(4000L);
        InventoryTransactionInput.Line noWarehouse = new InventoryTransactionInput.Line(
                11L, 100L, "M001", null, null, null, 5, "件", new BigDecimal("4000"));

        service.recordPurchaseIn(input(noWarehouse));

        InventoryTransaction saved = captureSaved();
        assertThat(saved.getWarehouseId()).isEqualTo(7L);
        assertThat(saved.getWarehouseName()).isEqualTo("库房A");
        verify(lockService).lockAll(java.util.List.of(new InventoryTransactionLockService.Dimension(100L, 7L)));
        verify(snapshotRepository).applyDelta(
                eq(100L), eq(7L), eq("M001"), eq("库房A"), eq(null), eq(5),
                argThat(value -> value.compareTo(new BigDecimal("20000.00")) == 0));
    }

    @Test
    void record_shouldSkipInvalidLine() {
        service.recordPurchaseIn(input(line(11L, 0, "4000")));

        verify(repository, never()).save(any());
    }

    @Test
    void softDeleteBySource_shouldFlagActiveTransactions() {
        InventoryTransaction transaction = new InventoryTransaction();
        transaction.setId(9L);
        transaction.setMaterialId(100L);
        transaction.setMaterialCode("M001");
        transaction.setWarehouseId(3L);
        transaction.setWarehouseName("库房B");
        transaction.setBatchNo("B001");
        transaction.setDirection((short) 1);
        transaction.setQuantity(5);
        transaction.setAmount(new BigDecimal("20000.00"));
        when(repository.findBySourceDocumentTypeAndSourceDocumentIdAndDeletedFlagFalse(
                "PURCHASE_INBOUND", 5L)).thenReturn(List.of(transaction));
        when(balanceReader.currentBalance(100L, 3L))
                .thenReturn(new InventoryBalanceTotals(5L, new BigDecimal("20000.00")));

        service.softDeleteBySource("PURCHASE_INBOUND", 5L);

        assertThat(transaction.isDeletedFlag()).isTrue();
        verify(lockService).lockAll(List.of(new InventoryTransactionLockService.Dimension(100L, 3L)));
        verify(snapshotRepository).applyDelta(
                eq(100L), eq(3L), eq("M001"), eq("库房B"), eq("B001"), eq(-5),
                argThat(value -> value.compareTo(new BigDecimal("-20000.00")) == 0));
        verify(repository).saveAll(List.of(transaction));
        verify(repository).flush();
    }

    @Test
    void softDeleteBySource_shouldRejectPositiveInboundReversalWhenBalanceInsufficient() {
        InventoryTransaction transaction = new InventoryTransaction();
        transaction.setId(9L);
        transaction.setMaterialId(100L);
        transaction.setMaterialCode("M001");
        transaction.setWarehouseId(3L);
        transaction.setWarehouseName("库房B");
        transaction.setDirection((short) 1);
        transaction.setQuantity(5);
        transaction.setAmount(new BigDecimal("20000.00"));
        when(repository.findBySourceDocumentTypeAndSourceDocumentIdAndDeletedFlagFalse(
                "PURCHASE_INBOUND", 5L)).thenReturn(List.of(transaction));
        when(balanceReader.currentBalance(100L, 3L))
                .thenReturn(new InventoryBalanceTotals(3L, new BigDecimal("12000.00")));

        assertThatThrownBy(() -> service.softDeleteBySource("PURCHASE_INBOUND", 5L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("库存不足，无法撤销入库")
                .hasMessageContaining("当前可用 3 件")
                .hasMessageContaining("本次需回退 5 件")
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(com.leo.erp.common.error.ErrorCode.BUSINESS_ERROR));

        assertThat(transaction.isDeletedFlag()).isFalse();
        verify(snapshotRepository, never()).applyDelta(any(), any(), any(), any(), any(), anyInt(), any());
        verify(repository, never()).saveAll(any());
    }

    @Test
    void softDeleteBySource_shouldRejectSalesReturnReversalWhenAggregatedDimensionExceedsBalance() {
        InventoryTransaction line1 = new InventoryTransaction();
        line1.setId(10L);
        line1.setMaterialId(100L);
        line1.setMaterialCode("M001");
        line1.setWarehouseId(3L);
        line1.setWarehouseName("库房B");
        line1.setDirection((short) 1);
        line1.setQuantity(6);
        line1.setAmount(new BigDecimal("18000.00"));
        InventoryTransaction line2 = new InventoryTransaction();
        line2.setId(11L);
        line2.setMaterialId(100L);
        line2.setMaterialCode("M001");
        line2.setWarehouseId(3L);
        line2.setWarehouseName("库房B");
        line2.setDirection((short) 1);
        line2.setQuantity(6);
        line2.setAmount(new BigDecimal("18000.00"));
        when(repository.findBySourceDocumentTypeAndSourceDocumentIdAndDeletedFlagFalse(
                "SALES_RETURN", 7L)).thenReturn(List.of(line1, line2));
        // 单行 6 <= 10，但同维度合计需回退 12 > 10，必须整单拒绝
        when(balanceReader.currentBalance(100L, 3L))
                .thenReturn(new InventoryBalanceTotals(10L, new BigDecimal("30000.00")));

        assertThatThrownBy(() -> service.softDeleteBySource("SALES_RETURN", 7L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("当前可用 10 件")
                .hasMessageContaining("本次需回退 12 件");

        verify(snapshotRepository, never()).applyDelta(any(), any(), any(), any(), any(), anyInt(), any());
        verify(repository, never()).saveAll(any());
    }

    @Test
    void softDeleteBySource_shouldAllowSalesOutboundReversalEvenWhenBalanceZero() {
        InventoryTransaction outbound = new InventoryTransaction();
        outbound.setId(12L);
        outbound.setMaterialId(100L);
        outbound.setMaterialCode("M001");
        outbound.setWarehouseId(3L);
        outbound.setWarehouseName("库房B");
        outbound.setDirection((short) -1);
        outbound.setQuantity(4);
        outbound.setAmount(new BigDecimal("-12000.00"));
        when(repository.findBySourceDocumentTypeAndSourceDocumentIdAndDeletedFlagFalse(
                "SALES_OUTBOUND", 8L)).thenReturn(List.of(outbound));

        service.softDeleteBySource("SALES_OUTBOUND", 8L);

        assertThat(outbound.isDeletedFlag()).isTrue();
        verify(balanceReader, never()).currentBalance(any(), any());
        verify(snapshotRepository).applyDelta(
                eq(100L), eq(3L), eq("M001"), eq("库房B"), eq(null), eq(4),
                argThat(value -> value.compareTo(new BigDecimal("12000.00")) == 0));
    }

    @Test
    void softDeleteBySource_shouldNoOpWhenNothingActive() {
        when(repository.findBySourceDocumentTypeAndSourceDocumentIdAndDeletedFlagFalse(
                "SALES_OUTBOUND", 5L)).thenReturn(List.of());

        service.softDeleteBySource("SALES_OUTBOUND", 5L);

        verify(repository, never()).saveAll(any());
    }

    @Test
    void softDeleteBySource_shouldIgnoreNullArguments() {
        service.softDeleteBySource(null, 5L);
        service.softDeleteBySource("SALES_OUTBOUND", null);

        verify(repository, never()).findBySourceDocumentTypeAndSourceDocumentIdAndDeletedFlagFalse(any(), any());
    }

    /**
     * 加锁顺序是互斥协议的一部分：必须先取 inv:backfill 共享锁，再取维度锁。
     * 顺序反了会与余额重建的排他锁形成交叉等待，且覆盖写窗口无法被关闭。
     */
    @Test
    void record_shouldAcquireBackfillSharedLockBeforeDimensionLocks() {
        service.recordPurchaseIn(input(line(11L, 5, "4000")));

        InOrder order = inOrder(lockService);
        order.verify(lockService).lockBackfillSharedTxScoped();
        order.verify(lockService).lockAll(any());
    }

    @Test
    void softDeleteBySource_shouldAcquireBackfillSharedLockBeforeDimensionLocks() {
        InventoryTransaction transaction = new InventoryTransaction();
        transaction.setId(9L);
        transaction.setMaterialId(100L);
        transaction.setWarehouseId(3L);
        transaction.setDirection((short) 1);
        transaction.setQuantity(5);
        transaction.setAmount(new BigDecimal("20000.00"));
        when(repository.findBySourceDocumentTypeAndSourceDocumentIdAndDeletedFlagFalse(
                "PURCHASE_INBOUND", 5L)).thenReturn(List.of(transaction));
        when(balanceReader.currentBalance(100L, 3L))
                .thenReturn(new InventoryBalanceTotals(5L, new BigDecimal("20000.00")));

        service.softDeleteBySource("PURCHASE_INBOUND", 5L);

        InOrder order = inOrder(lockService, balanceReader, snapshotRepository);
        order.verify(lockService).lockBackfillSharedTxScoped();
        order.verify(lockService).lockAll(any());
        order.verify(balanceReader).currentBalance(100L, 3L);
        order.verify(snapshotRepository).applyDelta(any(), any(), any(), any(), any(), anyInt(), any());
    }

    private InventoryTransaction captureSaved() {
        ArgumentCaptor<InventoryTransaction> captor = ArgumentCaptor.forClass(InventoryTransaction.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }
}
