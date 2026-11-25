package com.leo.erp.finance.receipt.service;

import com.leo.erp.finance.openingbalance.service.ProjectOpeningBalanceSettlementSyncService;
import com.leo.erp.finance.receipt.domain.entity.Receipt;
import com.leo.erp.finance.receipt.domain.entity.ReceiptAllocation;
import com.leo.erp.statement.api.StatementSettlementSyncCommand;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class ReceiptSettlementSyncService {

    private final StatementSettlementSyncCommand statementSettlementSyncCommand;
    private final ProjectOpeningBalanceSettlementSyncService openingBalanceSettlementSyncService;

    @Autowired
    public ReceiptSettlementSyncService(
            StatementSettlementSyncCommand statementSettlementSyncCommand,
            ProjectOpeningBalanceSettlementSyncService openingBalanceSettlementSyncService) {
        this.statementSettlementSyncCommand = statementSettlementSyncCommand;
        this.openingBalanceSettlementSyncService = openingBalanceSettlementSyncService;
    }

    void captureOriginalAllocationStatementIds(Receipt entity) {
        entity.setOriginalAllocationStatementIds(collectStatementIds(entity.getItems()));
        entity.setOriginalAllocationOpeningBalanceIds(collectOpeningBalanceIds(entity.getItems()));
    }

    Long resolveLegacySourceStatementId(Receipt entity) {
        return entity.getItems().size() == 1 ? entity.getItems().get(0).getSourceCustomerStatementId() : null;
    }

    void syncCustomerStatements(Receipt entity) {
        Set<Long> statementIds = new LinkedHashSet<>(entity.getOriginalAllocationStatementIds());
        statementIds.addAll(collectStatementIds(entity.getItems()));
        for (Long statementId : statementIds) {
            statementSettlementSyncCommand.syncCustomerStatement(statementId);
        }
        Set<Long> openingBalanceIds = new LinkedHashSet<>(entity.getOriginalAllocationOpeningBalanceIds());
        openingBalanceIds.addAll(collectOpeningBalanceIds(entity.getItems()));
        for (Long openingBalanceId : openingBalanceIds) {
            openingBalanceSettlementSyncService.syncOpeningBalance(openingBalanceId);
        }
    }

    private Set<Long> collectStatementIds(List<ReceiptAllocation> items) {
        Set<Long> statementIds = new LinkedHashSet<>();
        for (ReceiptAllocation item : items) {
            Long statementId = item.getSourceCustomerStatementId();
            if (statementId != null) {
                statementIds.add(statementId);
            }
        }
        return statementIds;
    }

    private Set<Long> collectOpeningBalanceIds(List<ReceiptAllocation> items) {
        Set<Long> openingBalanceIds = new LinkedHashSet<>();
        for (ReceiptAllocation item : items) {
            Long openingBalanceId = item.getSourceOpeningBalanceId();
            if (openingBalanceId != null) {
                openingBalanceIds.add(openingBalanceId);
            }
        }
        return openingBalanceIds;
    }
}
