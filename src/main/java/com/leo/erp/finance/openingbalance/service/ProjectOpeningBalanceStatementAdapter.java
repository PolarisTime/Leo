package com.leo.erp.finance.openingbalance.service;

import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.finance.openingbalance.repository.ProjectOpeningBalanceRepository;
import com.leo.erp.statement.api.ProjectOpeningBalancePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 客户对账单消费的项目期初往来批量查询端口实现。
 */
@Service
public class ProjectOpeningBalanceStatementAdapter implements ProjectOpeningBalancePort {

    private final ProjectOpeningBalanceRepository repository;

    public ProjectOpeningBalanceStatementAdapter(ProjectOpeningBalanceRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, ProjectOpeningBalanceSnapshot> findConfirmedByProjectIds(Collection<Long> projectIds) {
        if (projectIds == null || projectIds.isEmpty()) {
            return Map.of();
        }
        Set<Long> normalized = projectIds.stream()
                .filter(Objects::nonNull)
                .filter(id -> id > 0)
                .collect(Collectors.toSet());
        if (normalized.isEmpty()) {
            return Map.of();
        }
        Map<Long, ProjectOpeningBalanceSnapshot> result = new LinkedHashMap<>();
        for (ProjectOpeningBalanceRepository.ProjectConfirmedOpeningAggregate row :
                repository.aggregateConfirmedByProjectIds(normalized)) {
            BigDecimal remaining = TradeItemCalculator.scaleAmount(row.getOpeningRemainingAmount());
            BigDecimal advance = TradeItemCalculator.scaleAmount(row.getOpeningAdvanceAmount());
            BigDecimal netBalance = TradeItemCalculator.scaleAmount(remaining.subtract(advance));
            result.put(row.getProjectId(), new ProjectOpeningBalanceSnapshot(remaining, advance, netBalance));
        }
        return result;
    }
}
