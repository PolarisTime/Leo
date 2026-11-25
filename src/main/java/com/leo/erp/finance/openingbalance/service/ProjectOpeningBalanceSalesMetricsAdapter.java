package com.leo.erp.finance.openingbalance.service;

import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.finance.openingbalance.repository.ProjectOpeningBalanceRepository;
import com.leo.erp.sales.api.ProjectOpeningBalanceMetricsQuery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * 销售侧「项目销售汇总」消费的期初与收款聚合端口实现。
 */
@Service
public class ProjectOpeningBalanceSalesMetricsAdapter implements ProjectOpeningBalanceMetricsQuery {

    private final ProjectOpeningBalanceRepository openingBalanceRepository;
    private final ProjectOpeningBalanceAllocationQuery allocationQuery;

    public ProjectOpeningBalanceSalesMetricsAdapter(ProjectOpeningBalanceRepository openingBalanceRepository,
                                                    ProjectOpeningBalanceAllocationQuery allocationQuery) {
        this.openingBalanceRepository = openingBalanceRepository;
        this.allocationQuery = allocationQuery;
    }

    @Override
    @Transactional(readOnly = true)
    public ProjectOpeningBalanceMetrics findByProjectId(Long projectId) {
        if (projectId == null || projectId <= 0) {
            return ProjectOpeningBalanceMetrics.ZERO;
        }
        List<ProjectOpeningBalanceRepository.ProjectConfirmedOpeningAggregate> rows =
                openingBalanceRepository.aggregateConfirmedByProjectIds(List.of(projectId));
        BigDecimal openingReceivable = BigDecimal.ZERO.setScale(2);
        BigDecimal openingSettled = BigDecimal.ZERO.setScale(2);
        BigDecimal openingRemaining = BigDecimal.ZERO.setScale(2);
        BigDecimal openingAdvance = BigDecimal.ZERO.setScale(2);
        if (!rows.isEmpty()) {
            ProjectOpeningBalanceRepository.ProjectConfirmedOpeningAggregate row = rows.get(0);
            openingReceivable = TradeItemCalculator.scaleAmount(row.getOpeningReceivableAmount());
            openingSettled = TradeItemCalculator.scaleAmount(row.getOpeningSettledAmount());
            openingRemaining = TradeItemCalculator.scaleAmount(row.getOpeningRemainingAmount());
            openingAdvance = TradeItemCalculator.scaleAmount(row.getOpeningAdvanceAmount());
        }
        BigDecimal openingNetBalance = TradeItemCalculator.scaleAmount(openingRemaining.subtract(openingAdvance));
        BigDecimal projectAuditedReceiptAmount = TradeItemCalculator.scaleAmount(
                allocationQuery.sumAuditedCustomerReceiptAmountByProjectId(projectId)
        );
        return new ProjectOpeningBalanceMetrics(
                openingReceivable,
                openingSettled,
                openingRemaining,
                openingAdvance,
                openingNetBalance,
                projectAuditedReceiptAmount
        );
    }
}
