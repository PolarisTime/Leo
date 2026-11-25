package com.leo.erp.finance.receipt.service;

import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.finance.openingbalance.service.ProjectOpeningBalanceAllocationQuery;
import com.leo.erp.finance.receipt.repository.ReceiptAllocationRepository;
import com.leo.erp.finance.receipt.repository.ReceiptRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * 收款侧对项目期初往来查询端口的实现。
 */
@Service
public class ReceiptOpeningBalanceAllocationAdapter implements ProjectOpeningBalanceAllocationQuery {

    private final ReceiptAllocationRepository allocationRepository;
    private final ReceiptRepository receiptRepository;

    public ReceiptOpeningBalanceAllocationAdapter(ReceiptAllocationRepository allocationRepository,
                                                  ReceiptRepository receiptRepository) {
        this.allocationRepository = allocationRepository;
        this.receiptRepository = receiptRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal sumAuditedAllocatedAmountByOpeningBalanceId(Long openingBalanceId) {
        if (openingBalanceId == null) {
            return BigDecimal.ZERO;
        }
        return TradeItemCalculator.safeBigDecimal(
                allocationRepository.sumAllocatedAmountBySourceOpeningBalanceIdAndReceiptStatus(
                        openingBalanceId, StatusConstants.AUDITED));
    }

    @Override
    @Transactional(readOnly = true)
    public long countActiveAllocationsByOpeningBalanceId(Long openingBalanceId) {
        if (openingBalanceId == null) {
            return 0L;
        }
        return allocationRepository.countActiveAllocationsBySourceOpeningBalanceId(openingBalanceId);
    }

    @Override
    @Transactional(readOnly = true)
    public long countAuditedAllocationsByOpeningBalanceId(Long openingBalanceId) {
        if (openingBalanceId == null) {
            return 0L;
        }
        return allocationRepository.countBySourceOpeningBalanceIdAndReceiptStatus(
                openingBalanceId, StatusConstants.AUDITED);
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal sumAuditedCustomerReceiptAmountByProjectId(Long projectId) {
        if (projectId == null || projectId <= 0) {
            return BigDecimal.ZERO;
        }
        return TradeItemCalculator.safeBigDecimal(
                receiptRepository.sumCustomerAmountByProjectIdAndStatus(projectId, StatusConstants.AUDITED));
    }
}
