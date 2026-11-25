package com.leo.erp.finance.receipt.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.BusinessDocumentValidator;
import com.leo.erp.common.support.ManagedEntityItemSupport;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.finance.common.service.SettlementAllocationRule;
import com.leo.erp.finance.openingbalance.service.ProjectOpeningBalanceSnapshot;
import com.leo.erp.finance.receipt.domain.entity.Receipt;
import com.leo.erp.finance.receipt.domain.entity.ReceiptAllocation;
import com.leo.erp.finance.receipt.web.dto.ReceiptAllocationRequest;
import com.leo.erp.finance.receipt.web.dto.ReceiptRequest;
import com.leo.erp.statement.api.CustomerStatementApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

@Service
public class ReceiptAllocationService {

    static final String RECEIPT_STATUS_SETTLED = StatusConstants.AUDITED;

    private final ReceiptStatementAllocationValidator statementAllocationValidator;
    private final ReceiptOpeningBalanceAllocationValidator openingBalanceAllocationValidator;

    @Autowired
    public ReceiptAllocationService(ReceiptStatementAllocationValidator statementAllocationValidator,
                                    ReceiptOpeningBalanceAllocationValidator openingBalanceAllocationValidator) {
        this.statementAllocationValidator = statementAllocationValidator;
        this.openingBalanceAllocationValidator = openingBalanceAllocationValidator;
    }

    AllocationApplyResult applyAllocations(
            Receipt entity,
            ReceiptRequest request,
            String nextStatus,
            LongSupplier nextIdSupplier
    ) {
        List<ReceiptAllocationRequest> allocationRequests = normalizeAllocationRequests(entity, request);
        String resolvedCustomerCode = null;
        Long resolvedCustomerId = null;
        Long resolvedProjectId = null;
        SettlementCompanySnapshot settlementCompany = SettlementCompanySnapshot.EMPTY;
        BigDecimal totalAllocatedAmount = BigDecimal.ZERO;
        Map<Long, BigDecimal> requestStatementAllocatedMap = new HashMap<>();
        Map<Long, BigDecimal> requestOpeningAllocatedMap = new HashMap<>();
        List<ReceiptAllocation> items = ManagedEntityItemSupport.syncById(
                new ArrayList<>(entity.getItems()),
                allocationRequests,
                ReceiptAllocation::getId,
                ReceiptAllocationRequest::id,
                ReceiptAllocation::new,
                nextIdSupplier,
                ReceiptAllocation::setId
        );

        for (int i = 0; i < allocationRequests.size(); i++) {
            ReceiptAllocationRequest source = allocationRequests.get(i);
            int lineNo = i + 1;
            BigDecimal allocatedAmount = normalizeAllocatedAmount(source.allocatedAmount(), lineNo);
            AllocationSourceTarget target = resolveAllocationTarget(
                    source.sourceCustomerStatementId(),
                    source.sourceOpeningBalanceId(),
                    lineNo
            );
            ReceiptAllocation item = items.get(i);
            item.setReceipt(entity);
            item.setLineNo(lineNo);
            item.setAllocatedAmount(allocatedAmount);

            if (target.isStatement()) {
                CustomerStatementApi.Snapshot statement = statementAllocationValidator.validate(
                        request,
                        nextStatus,
                        entity.getId(),
                        target.statementId(),
                        allocatedAmount,
                        requestStatementAllocatedMap,
                        lineNo
                );
                resolvedCustomerId = mergeIdentity(resolvedCustomerId, statement.customerId(), "客户");
                resolvedProjectId = mergeIdentity(resolvedProjectId, statement.projectId(), "项目");
                resolvedCustomerCode = mergeCustomerCode(resolvedCustomerCode, statement.customerCode());
                settlementCompany = mergeSettlementCompany(
                        settlementCompany,
                        statement.settlementCompanyId(),
                        statement.settlementCompanyName(),
                        lineNo
                );
                item.setSourceCustomerStatementId(statement.id());
                item.setSourceOpeningBalanceId(null);
            } else {
                ProjectOpeningBalanceSnapshot opening = openingBalanceAllocationValidator.validate(
                        request,
                        nextStatus,
                        entity.getId(),
                        target.openingBalanceId(),
                        allocatedAmount,
                        requestOpeningAllocatedMap,
                        lineNo
                );
                resolvedCustomerId = mergeIdentity(resolvedCustomerId, opening.customerId(), "客户");
                resolvedProjectId = mergeIdentity(resolvedProjectId, opening.projectId(), "项目");
                resolvedCustomerCode = mergeCustomerCode(resolvedCustomerCode, opening.customerCode());
                settlementCompany = mergeSettlementCompany(
                        settlementCompany,
                        opening.settlementCompanyId(),
                        opening.settlementCompanyName(),
                        lineNo
                );
                item.setSourceCustomerStatementId(null);
                item.setSourceOpeningBalanceId(opening.id());
            }
            totalAllocatedAmount = totalAllocatedAmount.add(allocatedAmount);
        }

        if (totalAllocatedAmount.compareTo(TradeItemCalculator.safeBigDecimal(entity.getAmount())) > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "核销金额合计不能超过收款金额");
        }
        assertSettlementAllocationsComplete(
                nextStatus,
                allocationRequests.isEmpty(),
                totalAllocatedAmount,
                entity.getAmount()
        );
        entity.getItems().clear();
        entity.getItems().addAll(items);
        entity.getItems().sort(java.util.Comparator.comparing(ReceiptAllocation::getLineNo));
        return new AllocationApplyResult(
                resolvedCustomerId,
                resolvedProjectId,
                resolvedCustomerCode,
                settlementCompany.id(),
                settlementCompany.name(),
                totalAllocatedAmount,
                allocationRequests.isEmpty()
        );
    }

    void validateExistingAllocationsForSettlement(Receipt entity, String nextStatus) {
        if (!StatusConstants.AUDITED.equals(nextStatus)) {
            return;
        }
        if (entity.getItems().isEmpty()) {
            return;
        }
        ReceiptRequest request = toStatusOnlyRequest(entity);
        assertSettlementAllocationsComplete(
                nextStatus,
                entity.getItems().isEmpty(),
                totalAllocatedAmount(entity.getItems()),
                entity.getAmount()
        );
        Map<Long, BigDecimal> requestStatementAllocatedMap = new HashMap<>();
        Map<Long, BigDecimal> requestOpeningAllocatedMap = new HashMap<>();
        String resolvedCustomerCode = null;
        Long resolvedCustomerId = null;
        Long resolvedProjectId = null;
        SettlementCompanySnapshot settlementCompany = SettlementCompanySnapshot.EMPTY;
        for (int i = 0; i < entity.getItems().size(); i++) {
            ReceiptAllocation item = entity.getItems().get(i);
            int lineNo = i + 1;
            AllocationSourceTarget target = resolveAllocationTarget(
                    item.getSourceCustomerStatementId(),
                    item.getSourceOpeningBalanceId(),
                    lineNo
            );
            BigDecimal allocatedAmount = TradeItemCalculator.safeBigDecimal(item.getAllocatedAmount());
            if (target.isStatement()) {
                CustomerStatementApi.Snapshot statement = statementAllocationValidator.validate(
                        request,
                        nextStatus,
                        entity.getId(),
                        target.statementId(),
                        allocatedAmount,
                        requestStatementAllocatedMap,
                        lineNo
                );
                item.setSourceCustomerStatementId(statement.id());
                item.setSourceOpeningBalanceId(null);
                resolvedCustomerId = mergeIdentity(resolvedCustomerId, statement.customerId(), "客户");
                resolvedProjectId = mergeIdentity(resolvedProjectId, statement.projectId(), "项目");
                resolvedCustomerCode = mergeCustomerCode(resolvedCustomerCode, statement.customerCode());
                settlementCompany = mergeSettlementCompany(
                        settlementCompany,
                        statement.settlementCompanyId(),
                        statement.settlementCompanyName(),
                        lineNo
                );
            } else {
                ProjectOpeningBalanceSnapshot opening = openingBalanceAllocationValidator.validate(
                        request,
                        nextStatus,
                        entity.getId(),
                        target.openingBalanceId(),
                        allocatedAmount,
                        requestOpeningAllocatedMap,
                        lineNo
                );
                item.setSourceCustomerStatementId(null);
                item.setSourceOpeningBalanceId(opening.id());
                resolvedCustomerId = mergeIdentity(resolvedCustomerId, opening.customerId(), "客户");
                resolvedProjectId = mergeIdentity(resolvedProjectId, opening.projectId(), "项目");
                resolvedCustomerCode = mergeCustomerCode(resolvedCustomerCode, opening.customerCode());
                settlementCompany = mergeSettlementCompany(
                        settlementCompany,
                        opening.settlementCompanyId(),
                        opening.settlementCompanyName(),
                        lineNo
                );
            }
        }
        entity.setCustomerCode(mergeCustomerCode(entity.getCustomerCode(), resolvedCustomerCode));
        entity.setCustomerId(mergeIdentity(entity.getCustomerId(), resolvedCustomerId, "客户"));
        entity.setProjectId(mergeIdentity(entity.getProjectId(), resolvedProjectId, "项目"));
        entity.setSettlementCompanyId(settlementCompany.id());
        entity.setSettlementCompanyName(settlementCompany.name());
    }

    String mergeCustomerCode(String currentCode, String nextCode) {
        String normalizedCurrentCode = BusinessDocumentValidator.trimToNull(currentCode);
        String normalizedNextCode = BusinessDocumentValidator.trimToNull(nextCode);
        if (normalizedCurrentCode == null) {
            return normalizedNextCode;
        }
        if (normalizedNextCode == null || normalizedCurrentCode.equals(normalizedNextCode)) {
            return normalizedCurrentCode;
        }
        throw new BusinessException(ErrorCode.BUSINESS_ERROR, "同一收款单不能核销不同客户编码的来源单据");
    }

    private Long mergeIdentity(Long currentId, Long nextId, String label) {
        if (currentId == null) {
            return nextId;
        }
        if (nextId == null || currentId.equals(nextId)) {
            return currentId;
        }
        throw new BusinessException(ErrorCode.BUSINESS_ERROR, "同一收款单不能核销不同" + label + "ID的来源单据");
    }

    BigDecimal totalAllocatedAmount(List<ReceiptAllocation> items) {
        return items.stream()
                .map(ReceiptAllocation::getAllocatedAmount)
                .map(TradeItemCalculator::safeBigDecimal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    List<ReceiptAllocationRequest> normalizeAllocationRequests(Receipt entity, ReceiptRequest request) {
        if (request.items() != null && !request.items().isEmpty()) {
            return request.items();
        }
        if (request.sourceCustomerStatementId() == null) {
            if (request.items() == null && !entity.getItems().isEmpty()) {
                return entity.getItems().stream()
                        .map(item -> new ReceiptAllocationRequest(
                                item.getId(),
                                item.getSourceCustomerStatementId(),
                                item.getSourceOpeningBalanceId(),
                                item.getAllocatedAmount()
                        ))
                        .toList();
            }
            return List.of();
        }
        return List.of(new ReceiptAllocationRequest(
                null, request.sourceCustomerStatementId(), null, request.amount()));
    }

    private AllocationSourceTarget resolveAllocationTarget(Long statementId, Long openingBalanceId, int lineNo) {
        if (statementId == null && openingBalanceId == null) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "第" + lineNo + "行核销来源不能为空，请选择客户对账单或项目期初欠款"
            );
        }
        if (statementId != null && openingBalanceId != null) {
            throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "第" + lineNo + "行不能同时关联客户对账单与项目期初欠款"
            );
        }
        return new AllocationSourceTarget(statementId, openingBalanceId);
    }

    private void assertSettlementAllocationsComplete(String nextStatus,
                                                     boolean allocationEmpty,
                                                     BigDecimal totalAllocatedAmount,
                                                     BigDecimal receiptAmount) {
        SettlementAllocationRule.requireCompleteForSettledStatus(
                nextStatus,
                StatusConstants.AUDITED,
                allocationEmpty,
                totalAllocatedAmount,
                receiptAmount,
                "已审核状态必须填写核销明细",
                "收款金额必须等于核销金额合计"
        );
    }

    private ReceiptRequest toStatusOnlyRequest(Receipt entity) {
        return new ReceiptRequest(
                entity.getReceiptNo(),
                entity.getCustomerId(),
                entity.getCustomerCode(),
                entity.getCustomerName(),
                entity.getProjectId(),
                entity.getProjectName(),
                entity.getSettlementCompanyId(),
                entity.getSettlementCompanyName(),
                entity.getSourceCustomerStatementId(),
                entity.getReceiptDate(),
                entity.getPayType(),
                entity.getAmount(),
                entity.getStatus(),
                entity.getOperatorName(),
                entity.getRemark(),
                entity.getItems().stream()
                        .map(item -> new ReceiptAllocationRequest(
                                item.getId(),
                                item.getSourceCustomerStatementId(),
                                item.getSourceOpeningBalanceId(),
                                item.getAllocatedAmount()
                        ))
                        .toList()
        );
    }

    private BigDecimal normalizeAllocatedAmount(BigDecimal allocatedAmount, int lineNo) {
        return SettlementAllocationRule.requirePositiveAmount(allocatedAmount, lineNo);
    }

    private SettlementCompanySnapshot mergeSettlementCompany(SettlementCompanySnapshot current,
                                                             Long companyId,
                                                             String companyName,
                                                             int lineNo) {
        SettlementCompanySnapshot next = new SettlementCompanySnapshot(
                companyId,
                BusinessDocumentValidator.trimToNull(companyName)
        );
        if (next.isEmpty()) {
            return current;
        }
        if (current.isEmpty()) {
            return next;
        }
        if (!current.equals(next)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "第" + lineNo + "行核销来源结算主体与收款单不一致");
        }
        return current;
    }

    private record AllocationSourceTarget(Long statementId, Long openingBalanceId) {
        boolean isStatement() {
            return statementId != null;
        }
    }

    record AllocationApplyResult(
            Long customerId,
            Long projectId,
            String customerCode,
            Long settlementCompanyId,
            String settlementCompanyName,
            BigDecimal totalAllocatedAmount,
            boolean allocationEmpty
    ) {
    }

    private record SettlementCompanySnapshot(Long id, String name) {

        private static final SettlementCompanySnapshot EMPTY = new SettlementCompanySnapshot(null, null);

        boolean isEmpty() {
            return id == null && name == null;
        }
    }
}
