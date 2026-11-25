package com.leo.erp.finance.receipt.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.BusinessDocumentValidator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.finance.common.service.SettlementAllocationRule;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalanceTypes;
import com.leo.erp.finance.openingbalance.service.ProjectOpeningBalanceLookupService;
import com.leo.erp.finance.openingbalance.service.ProjectOpeningBalanceSnapshot;
import com.leo.erp.finance.receipt.repository.ReceiptAllocationRepository;
import com.leo.erp.finance.receipt.web.dto.ReceiptRequest;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/**
 * 收款单核销项目期初欠款的业务校验器。
 */
@Service
public class ReceiptOpeningBalanceAllocationValidator {

    private static final Set<String> SETTLEABLE_OPENING_STATUS = Set.of(StatusConstants.CONFIRMED);

    private final ReceiptAllocationRepository receiptAllocationRepository;
    private final ProjectOpeningBalanceLookupService openingBalanceLookupService;

    public ReceiptOpeningBalanceAllocationValidator(ReceiptAllocationRepository receiptAllocationRepository,
                                                    ProjectOpeningBalanceLookupService openingBalanceLookupService) {
        this.receiptAllocationRepository = receiptAllocationRepository;
        this.openingBalanceLookupService = openingBalanceLookupService;
    }

    ProjectOpeningBalanceSnapshot validate(ReceiptRequest request,
                                           String normalizedStatus,
                                           Long currentReceiptId,
                                           Long sourceOpeningBalanceId,
                                           BigDecimal allocatedAmount,
                                           Map<Long, BigDecimal> requestOpeningAllocatedMap,
                                           int lineNo) {
        ProjectOpeningBalanceSnapshot opening = openingBalanceLookupService.requireActiveById(sourceOpeningBalanceId);
        if (!ProjectOpeningBalanceTypes.isReceivable(opening.balanceType())) {
            throw new BusinessException(
                    ErrorCode.BUSINESS_ERROR,
                    "第" + lineNo + "行期初记录为期初预收，不能作为收款核销标的"
            );
        }
        requireSameIdentity(
                request.customerId(),
                opening.customerId(),
                "第" + lineNo + "行期初记录客户ID与收款单不一致",
                "第" + lineNo + "行期初记录缺少客户ID"
        );
        requireSameIdentity(
                request.projectId(),
                opening.projectId(),
                "第" + lineNo + "行期初记录项目ID与收款单不一致",
                "第" + lineNo + "行期初记录缺少项目ID"
        );
        requireSameIdentity(
                request.settlementCompanyId(),
                opening.settlementCompanyId(),
                "第" + lineNo + "行期初记录结算主体与收款单不一致",
                "第" + lineNo + "行期初记录缺少结算主体"
        );
        BusinessDocumentValidator.requireSameText(
                request.customerName(),
                opening.customerName(),
                "第" + lineNo + "行期初记录客户与收款单客户不一致"
        );
        BusinessDocumentValidator.requireSameText(
                request.projectName(),
                opening.projectName(),
                "第" + lineNo + "行期初记录项目与收款单项目不一致"
        );
        BusinessDocumentValidator.requireSameOptionalCode(
                request.customerCode(),
                opening.customerCode(),
                "第" + lineNo + "行期初记录客户编码与收款单客户编码不一致"
        );
        if (requestOpeningAllocatedMap.containsKey(opening.id())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "同一收款单不能重复核销同一项目期初记录");
        }
        if (ReceiptAllocationService.RECEIPT_STATUS_SETTLED.equals(normalizedStatus)) {
            BusinessDocumentValidator.requireStatusIn(
                    opening.status(),
                    SETTLEABLE_OPENING_STATUS,
                    "第" + lineNo + "行项目期初欠款未确认，不能核销"
            );
            BigDecimal settledAmount = TradeItemCalculator.safeBigDecimal(
                    receiptAllocationRepository
                            .sumAllocatedAmountBySourceOpeningBalanceIdAndReceiptStatusExcludingReceiptId(
                                    opening.id(),
                                    ReceiptAllocationService.RECEIPT_STATUS_SETTLED,
                                    currentReceiptId
                            )
            );
            SettlementAllocationRule.assertWithinAllocatedLimit(
                    settledAmount,
                    allocatedAmount,
                    opening.openingAmount(),
                    "第" + lineNo + "行关联项目期初欠款累计核销金额不能超过期初金额"
            );
        }
        requestOpeningAllocatedMap.put(opening.id(), allocatedAmount);
        return opening;
    }

    private void requireSameIdentity(Long requestedId,
                                     Long sourceId,
                                     String conflictMessage,
                                     String missingMessage) {
        if (sourceId == null) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, missingMessage);
        }
        if (requestedId != null && !requestedId.equals(sourceId)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, conflictMessage);
        }
    }
}
