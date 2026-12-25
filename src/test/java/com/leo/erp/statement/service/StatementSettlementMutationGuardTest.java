package com.leo.erp.statement.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.statement.api.StatementSettlementAllocationPort;
import com.leo.erp.statement.customer.domain.entity.CustomerStatement;
import com.leo.erp.statement.customer.repository.CustomerStatementRepository;
import com.leo.erp.statement.freight.domain.entity.FreightStatement;
import com.leo.erp.statement.freight.repository.FreightStatementRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * StatementSettlementMutationGuard 回归测试：
 * 1. 已审核核销报错使用中文「已收款」「已付款」而非英文枚举码 RECEIVED/PAID；
 * 2. 存在草稿收/付款单引用时同样阻止删除或变更对账单，防止留下孤儿草稿核销。
 */
@ExtendWith(MockitoExtension.class)
class StatementSettlementMutationGuardTest {

    @Mock
    private StatementSettlementAllocationPort settlementAllocationPort;

    @Mock
    private CustomerStatementRepository customerStatementRepository;

    @Mock
    private FreightStatementRepository freightStatementRepository;

    @InjectMocks
    private StatementSettlementMutationGuard guard;

    @Test
    void customerStatement_withSettledReceipt_shouldFormatChineseLabelInsteadOfRawCode() {
        when(customerStatementRepository.findByIdAndDeletedFlagFalseForSettlementUpdate(10L))
                .thenReturn(Optional.of(new CustomerStatement()));
        when(settlementAllocationPort.countReceiptAllocations(10L, StatusConstants.AUDITED)).thenReturn(1L);

        assertThatThrownBy(() -> guard.assertNoSettledAllocations(
                StatementSettlementMutationGuard.StatementType.CUSTOMER, 10L, "删除"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("客户对账单已存在已收款核销，不能删除")
                .hasMessageNotContaining("RECEIVED");
    }

    @Test
    void freightStatement_withSettledPayment_shouldFormatChineseLabelInsteadOfRawCode() {
        when(freightStatementRepository.findByIdAndDeletedFlagFalseForSettlementUpdate(20L))
                .thenReturn(Optional.of(new FreightStatement()));
        when(settlementAllocationPort.countPaymentAllocations(20L, "物流商", StatusConstants.AUDITED)).thenReturn(2L);

        assertThatThrownBy(() -> guard.assertNoSettledAllocations(
                StatementSettlementMutationGuard.StatementType.FREIGHT, 20L, "反审核"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("物流对账单已存在已付款核销，不能反审核")
                .hasMessageNotContaining("PAID");
    }

    @Test
    void customerStatement_withDraftReceipt_shouldBlockDeletion() {
        when(customerStatementRepository.findByIdAndDeletedFlagFalseForSettlementUpdate(10L))
                .thenReturn(Optional.of(new CustomerStatement()));
        when(settlementAllocationPort.countReceiptAllocations(10L, StatusConstants.AUDITED)).thenReturn(0L);
        when(settlementAllocationPort.countReceiptAllocations(10L, StatusConstants.DRAFT)).thenReturn(1L);

        assertThatThrownBy(() -> guard.assertNoSettledAllocations(
                StatementSettlementMutationGuard.StatementType.CUSTOMER, 10L, "删除"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("客户对账单已存在草稿收款单引用，不能删除");
    }

    @Test
    void freightStatement_withDraftPayment_shouldBlockDeletion() {
        when(freightStatementRepository.findByIdAndDeletedFlagFalseForSettlementUpdate(20L))
                .thenReturn(Optional.of(new FreightStatement()));
        when(settlementAllocationPort.countPaymentAllocations(20L, "物流商", StatusConstants.AUDITED)).thenReturn(0L);
        when(settlementAllocationPort.countPaymentAllocations(20L, "物流商", StatusConstants.DRAFT)).thenReturn(1L);

        assertThatThrownBy(() -> guard.assertNoSettledAllocations(
                StatementSettlementMutationGuard.StatementType.FREIGHT, 20L, "删除"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("物流对账单已存在草稿付款单引用，不能删除");
    }

    @Test
    void statement_withNoSettledOrDraftAllocations_shouldPass() {
        when(customerStatementRepository.findByIdAndDeletedFlagFalseForSettlementUpdate(10L))
                .thenReturn(Optional.of(new CustomerStatement()));
        when(settlementAllocationPort.countReceiptAllocations(10L, StatusConstants.AUDITED)).thenReturn(0L);
        when(settlementAllocationPort.countReceiptAllocations(10L, StatusConstants.DRAFT)).thenReturn(0L);

        assertThatCode(() -> guard.assertNoSettledAllocations(
                StatementSettlementMutationGuard.StatementType.CUSTOMER, 10L, "删除"))
                .doesNotThrowAnyException();
    }
}
