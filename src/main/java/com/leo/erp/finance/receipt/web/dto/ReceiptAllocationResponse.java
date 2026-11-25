package com.leo.erp.finance.receipt.web.dto;

import java.math.BigDecimal;

public record ReceiptAllocationResponse(
        Long id,
        Integer lineNo,
        Long sourceCustomerStatementId,
        String statementNo,
        Long sourceOpeningBalanceId,
        String openingBalanceNo,
        BigDecimal openingRemainingAmount,
        String projectName,
        BigDecimal statementBalanceAmount,
        BigDecimal allocatedAmount
) {
    /** 兼容旧七参构造（仅关联客户对账单）。 */
    public ReceiptAllocationResponse(Long id,
                                     Integer lineNo,
                                     Long sourceCustomerStatementId,
                                     String statementNo,
                                     String projectName,
                                     BigDecimal statementBalanceAmount,
                                     BigDecimal allocatedAmount) {
        this(id, lineNo, sourceCustomerStatementId, statementNo, null, null, null,
                projectName, statementBalanceAmount, allocatedAmount);
    }
}
