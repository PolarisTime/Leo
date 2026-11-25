package com.leo.erp.finance.receipt.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.finance.openingbalance.service.ProjectOpeningBalanceLookupService;
import com.leo.erp.finance.openingbalance.service.ProjectOpeningBalanceSnapshot;
import com.leo.erp.finance.receipt.domain.entity.Receipt;
import com.leo.erp.finance.receipt.repository.ReceiptAllocationRepository;
import com.leo.erp.finance.receipt.web.dto.ReceiptAllocationRequest;
import com.leo.erp.finance.receipt.web.dto.ReceiptRequest;
import com.leo.erp.statement.api.CustomerStatementApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReceiptAllocationOpeningBalanceTest {

    private static final long CUSTOMER_ID = 10L;
    private static final long PROJECT_ID = 20L;
    private static final long COMPANY_ID = 30L;
    private static final long STATEMENT_ID = 40L;
    private static final long OPENING_ID = 50L;

    @Mock
    private ReceiptAllocationRepository allocationRepository;
    @Mock
    private CustomerStatementApi customerStatementApi;
    @Mock
    private ProjectOpeningBalanceLookupService openingBalanceLookupService;

    private ReceiptAllocationService allocationService;

    @BeforeEach
    void setUp() {
        ReceiptStatementAllocationValidator statementValidator =
                new ReceiptStatementAllocationValidator(allocationRepository, customerStatementApi);
        ReceiptOpeningBalanceAllocationValidator openingValidator =
                new ReceiptOpeningBalanceAllocationValidator(allocationRepository, openingBalanceLookupService);
        allocationService = new ReceiptAllocationService(statementValidator, openingValidator);
    }

    private ProjectOpeningBalanceSnapshot openingSnapshot(String balanceType, String status, String openingAmount) {
        return new ProjectOpeningBalanceSnapshot(
                OPENING_ID, "OB-50", PROJECT_ID, "项目A",
                CUSTOMER_ID, "C001", "客户A",
                COMPANY_ID, "主体A",
                balanceType, LocalDate.of(2025, 12, 31),
                new BigDecimal(openingAmount), BigDecimal.ZERO, new BigDecimal(openingAmount),
                status, null);
    }

    private CustomerStatementApi.Snapshot statementSnapshot() {
        return new CustomerStatementApi.Snapshot(
                STATEMENT_ID, "DZ-40", CUSTOMER_ID, "C001", "客户A",
                PROJECT_ID, "项目A", COMPANY_ID, "主体A",
                new BigDecimal("5000.00"), new BigDecimal("5000.00"),
                StatusConstants.CONFIRMED, StatusConstants.STATEMENT_DIRECTION_BLUE);
    }

    private ReceiptRequest receiptRequest(String amount, List<ReceiptAllocationRequest> items) {
        return new ReceiptRequest(
                "RC-1", CUSTOMER_ID, "C001", "客户A", PROJECT_ID, "项目A",
                COMPANY_ID, "主体A", null, LocalDate.of(2026, 9, 1), "银行转账",
                new BigDecimal(amount), StatusConstants.DRAFT, "经办人", null, items);
    }

    @Test
    void applyAllocations_supportsMixedStatementAndOpeningBalance() {
        when(customerStatementApi.requireActiveAllocatableById(STATEMENT_ID)).thenReturn(statementSnapshot());
        when(openingBalanceLookupService.requireActiveById(OPENING_ID))
                .thenReturn(openingSnapshot("RECEIVABLE", StatusConstants.CONFIRMED, "10000.00"));
        when(allocationRepository.sumAllocatedAmountBySourceStatementIdAndReceiptStatusExcludingReceiptId(
                STATEMENT_ID, StatusConstants.AUDITED, 1L)).thenReturn(BigDecimal.ZERO);
        when(allocationRepository.sumAllocatedAmountBySourceOpeningBalanceIdAndReceiptStatusExcludingReceiptId(
                OPENING_ID, StatusConstants.AUDITED, 1L)).thenReturn(new BigDecimal("2000.00"));

        Receipt receipt = new Receipt();
        receipt.setId(1L);
        receipt.setAmount(new BigDecimal("9000.00"));
        ReceiptRequest request = receiptRequest("9000.00", List.of(
                new ReceiptAllocationRequest(null, STATEMENT_ID, null, new BigDecimal("3000.00")),
                new ReceiptAllocationRequest(null, null, OPENING_ID, new BigDecimal("6000.00"))
        ));

        AtomicLong idSeq = new AtomicLong(100);
        ReceiptAllocationService.AllocationApplyResult result = allocationService.applyAllocations(
                receipt, request, StatusConstants.AUDITED, idSeq::incrementAndGet);

        assertThat(result.customerId()).isEqualTo(CUSTOMER_ID);
        assertThat(result.projectId()).isEqualTo(PROJECT_ID);
        assertThat(result.totalAllocatedAmount()).isEqualByComparingTo("9000.00");
        assertThat(receipt.getItems()).hasSize(2);
        assertThat(receipt.getItems().get(0).getSourceCustomerStatementId()).isEqualTo(STATEMENT_ID);
        assertThat(receipt.getItems().get(0).getSourceOpeningBalanceId()).isNull();
        assertThat(receipt.getItems().get(1).getSourceCustomerStatementId()).isNull();
        assertThat(receipt.getItems().get(1).getSourceOpeningBalanceId()).isEqualTo(OPENING_ID);
    }

    @Test
    void applyAllocations_rejectsAdvanceOpeningBalance() {
        when(openingBalanceLookupService.requireActiveById(OPENING_ID))
                .thenReturn(openingSnapshot("ADVANCE", StatusConstants.CONFIRMED, "5000.00"));

        Receipt receipt = new Receipt();
        receipt.setId(1L);
        receipt.setAmount(new BigDecimal("1000.00"));
        ReceiptRequest request = receiptRequest("1000.00", List.of(
                new ReceiptAllocationRequest(null, null, OPENING_ID, new BigDecimal("1000.00"))
        ));

        assertThatThrownBy(() -> allocationService.applyAllocations(
                receipt, request, StatusConstants.DRAFT, () -> 101L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("期初预收，不能作为收款核销标的");
    }

    @Test
    void applyAllocations_rejectsDraftOpeningBalanceOnAudit() {
        when(openingBalanceLookupService.requireActiveById(OPENING_ID))
                .thenReturn(openingSnapshot("RECEIVABLE", StatusConstants.DRAFT, "5000.00"));

        Receipt receipt = new Receipt();
        receipt.setId(1L);
        receipt.setAmount(new BigDecimal("1000.00"));
        ReceiptRequest request = receiptRequest("1000.00", List.of(
                new ReceiptAllocationRequest(null, null, OPENING_ID, new BigDecimal("1000.00"))
        ));

        assertThatThrownBy(() -> allocationService.applyAllocations(
                receipt, request, StatusConstants.AUDITED, () -> 101L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("项目期初欠款未确认，不能核销");
    }

    @Test
    void applyAllocations_rejectsOverAllocatingOpeningBalance() {
        when(openingBalanceLookupService.requireActiveById(OPENING_ID))
                .thenReturn(openingSnapshot("RECEIVABLE", StatusConstants.CONFIRMED, "5000.00"));
        when(allocationRepository.sumAllocatedAmountBySourceOpeningBalanceIdAndReceiptStatusExcludingReceiptId(
                OPENING_ID, StatusConstants.AUDITED, 1L)).thenReturn(new BigDecimal("4500.00"));

        Receipt receipt = new Receipt();
        receipt.setId(1L);
        receipt.setAmount(new BigDecimal("600.00"));
        ReceiptRequest request = receiptRequest("600.00", List.of(
                new ReceiptAllocationRequest(null, null, OPENING_ID, new BigDecimal("600.00"))
        ));

        assertThatThrownBy(() -> allocationService.applyAllocations(
                receipt, request, StatusConstants.AUDITED, () -> 101L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能超过期初金额");
    }

    @Test
    void applyAllocations_rejectsBothOrNeitherSourcesOnSameLine() {
        Receipt receipt = new Receipt();
        receipt.setId(1L);
        receipt.setAmount(new BigDecimal("1000.00"));

        ReceiptRequest both = receiptRequest("1000.00", List.of(
                new ReceiptAllocationRequest(null, STATEMENT_ID, OPENING_ID, new BigDecimal("1000.00"))
        ));
        assertThatThrownBy(() -> allocationService.applyAllocations(
                receipt, both, StatusConstants.DRAFT, () -> 101L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能同时关联");

        ReceiptRequest neither = receiptRequest("1000.00", List.of(
                new ReceiptAllocationRequest(null, null, null, new BigDecimal("1000.00"))
        ));
        assertThatThrownBy(() -> allocationService.applyAllocations(
                receipt, neither, StatusConstants.DRAFT, () -> 101L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("核销来源不能为空");
    }
}
