package com.leo.erp.finance.receipt.service;

import com.leo.erp.finance.openingbalance.service.ProjectOpeningBalanceLookupService;
import com.leo.erp.finance.openingbalance.service.ProjectOpeningBalanceSnapshot;
import com.leo.erp.finance.receipt.domain.entity.Receipt;
import com.leo.erp.finance.receipt.domain.entity.ReceiptAllocation;
import com.leo.erp.finance.receipt.web.dto.ReceiptAllocationResponse;
import com.leo.erp.statement.api.CustomerStatementApi;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ReceiptAllocationResponseAssembler {

    private final CustomerStatementApi customerStatementApi;
    private final ProjectOpeningBalanceLookupService openingBalanceLookupService;

    public ReceiptAllocationResponseAssembler(CustomerStatementApi customerStatementApi,
                                              ProjectOpeningBalanceLookupService openingBalanceLookupService) {
        this.customerStatementApi = customerStatementApi;
        this.openingBalanceLookupService = openingBalanceLookupService;
    }

    List<ReceiptAllocationResponse> toResponses(Receipt entity) {
        Set<Long> openingBalanceIds = entity.getItems().stream()
                .map(ReceiptAllocation::getSourceOpeningBalanceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ProjectOpeningBalanceSnapshot> openingMap =
                openingBalanceLookupService.findActiveByIds(openingBalanceIds);
        return entity.getItems().stream()
                .map(item -> toResponse(item, openingMap))
                .toList();
    }

    private ReceiptAllocationResponse toResponse(ReceiptAllocation item,
                                                 Map<Long, ProjectOpeningBalanceSnapshot> openingMap) {
        CustomerStatementApi.Snapshot statement = findCustomerStatement(item.getSourceCustomerStatementId());
        ProjectOpeningBalanceSnapshot opening = item.getSourceOpeningBalanceId() == null
                ? null
                : openingMap.get(item.getSourceOpeningBalanceId());
        String projectName = statement != null
                ? statement.projectName()
                : (opening != null ? opening.projectName() : null);
        return new ReceiptAllocationResponse(
                item.getId(),
                item.getLineNo(),
                item.getSourceCustomerStatementId(),
                statement == null ? null : statement.statementNo(),
                item.getSourceOpeningBalanceId(),
                opening == null ? null : opening.balanceNo(),
                opening == null ? null : opening.remainingAmount(),
                projectName,
                statement == null ? BigDecimal.ZERO : statement.closingAmount(),
                item.getAllocatedAmount()
        );
    }

    private CustomerStatementApi.Snapshot findCustomerStatement(Long statementId) {
        return statementId == null ? null : customerStatementApi.findActiveById(statementId).orElse(null);
    }
}
