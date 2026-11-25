package com.leo.erp.finance.openingbalance.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalance;
import com.leo.erp.finance.openingbalance.repository.ProjectOpeningBalanceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectOpeningBalanceSettlementSyncServiceTest {

    @Mock
    private ProjectOpeningBalanceRepository repository;
    @Mock
    private ProjectOpeningBalanceAllocationQuery allocationQuery;

    private ProjectOpeningBalanceSettlementSyncService service;

    @BeforeEach
    void setUp() {
        service = new ProjectOpeningBalanceSettlementSyncService(repository, allocationQuery);
    }

    @Test
    void syncOpeningBalance_updatesSettledAndRemainingForReceivable() {
        ProjectOpeningBalance entity = new ProjectOpeningBalance();
        entity.setId(11L);
        entity.setBalanceType("RECEIVABLE");
        entity.setStatus(StatusConstants.CONFIRMED);
        entity.setOpeningAmount(new BigDecimal("100000.00"));
        entity.setSettledAmount(BigDecimal.ZERO);
        entity.setRemainingAmount(new BigDecimal("100000.00"));

        when(repository.findByIdAndDeletedFlagFalseForSettlementUpdate(11L)).thenReturn(Optional.of(entity));
        when(allocationQuery.sumAuditedAllocatedAmountByOpeningBalanceId(11L))
                .thenReturn(new BigDecimal("35000.00"));

        service.syncOpeningBalance(11L);

        assertThat(entity.getSettledAmount()).isEqualByComparingTo("35000.00");
        assertThat(entity.getRemainingAmount()).isEqualByComparingTo("65000.00");
        verify(repository).save(entity);
    }

    @Test
    void syncOpeningBalance_rejectsOverAllocation() {
        ProjectOpeningBalance entity = new ProjectOpeningBalance();
        entity.setId(12L);
        entity.setBalanceType("RECEIVABLE");
        entity.setStatus(StatusConstants.CONFIRMED);
        entity.setOpeningAmount(new BigDecimal("50000.00"));

        when(repository.findByIdAndDeletedFlagFalseForSettlementUpdate(12L)).thenReturn(Optional.of(entity));
        when(allocationQuery.sumAuditedAllocatedAmountByOpeningBalanceId(12L))
                .thenReturn(new BigDecimal("50000.01"));

        assertThatThrownBy(() -> service.syncOpeningBalance(12L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能超过期初金额");
        verify(repository, never()).save(any());
    }

    @Test
    void syncOpeningBalance_rejectsSettledAmountOnAdvance() {
        ProjectOpeningBalance entity = new ProjectOpeningBalance();
        entity.setId(13L);
        entity.setBalanceType("ADVANCE");
        entity.setStatus(StatusConstants.CONFIRMED);
        entity.setOpeningAmount(new BigDecimal("20000.00"));

        when(repository.findByIdAndDeletedFlagFalseForSettlementUpdate(13L)).thenReturn(Optional.of(entity));
        when(allocationQuery.sumAuditedAllocatedAmountByOpeningBalanceId(13L))
                .thenReturn(new BigDecimal("100.00"));

        assertThatThrownBy(() -> service.syncOpeningBalance(13L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("期初预收记录不能被收款单核销");
        verify(repository, never()).save(any());
    }
}
