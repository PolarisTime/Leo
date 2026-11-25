package com.leo.erp.finance.openingbalance.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalance;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalanceTypes;
import com.leo.erp.finance.openingbalance.repository.ProjectOpeningBalanceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * 项目期初欠款核销进度同步服务。
 *
 * <p>收款单保存、审核或删除时，按已审核收款单的核销明细重新汇总 {@code settledAmount}
 * 并回写 {@code remainingAmount = openingAmount - settledAmount}，作为核销进度的唯一写入点。</p>
 */
@Service
public class ProjectOpeningBalanceSettlementSyncService {

    private final ProjectOpeningBalanceRepository repository;
    private final ProjectOpeningBalanceAllocationQuery allocationQuery;

    public ProjectOpeningBalanceSettlementSyncService(ProjectOpeningBalanceRepository repository,
                                                      ProjectOpeningBalanceAllocationQuery allocationQuery) {
        this.repository = repository;
        this.allocationQuery = allocationQuery;
    }

    @Transactional
    public void syncOpeningBalance(Long openingBalanceId) {
        if (openingBalanceId == null) {
            return;
        }
        ProjectOpeningBalance entity = repository.findByIdAndDeletedFlagFalseForSettlementUpdate(openingBalanceId)
                .orElse(null);
        if (entity == null) {
            return;
        }
        BigDecimal settledAmount = TradeItemCalculator.scaleAmount(
                allocationQuery.sumAuditedAllocatedAmountByOpeningBalanceId(openingBalanceId)
        );
        if (!ProjectOpeningBalanceTypes.isReceivable(entity.getBalanceType())) {
            if (settledAmount.compareTo(BigDecimal.ZERO) > 0) {
                throw new BusinessException(ErrorCode.BUSINESS_ERROR, "期初预收记录不能被收款单核销");
            }
            entity.setSettledAmount(BigDecimal.ZERO.setScale(2));
            entity.setRemainingAmount(BigDecimal.ZERO.setScale(2));
            repository.save(entity);
            return;
        }
        BigDecimal openingAmount = TradeItemCalculator.scaleAmount(entity.getOpeningAmount());
        if (settledAmount.compareTo(openingAmount) > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "项目期初欠款累计核销金额不能超过期初金额");
        }
        entity.setSettledAmount(settledAmount);
        entity.setRemainingAmount(TradeItemCalculator.scaleAmount(openingAmount.subtract(settledAmount)));
        repository.save(entity);
    }
}
