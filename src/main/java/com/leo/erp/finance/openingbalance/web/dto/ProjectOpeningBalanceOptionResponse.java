package com.leo.erp.finance.openingbalance.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 收款单核销候选：已确认且尚有未核销余额的项目期初欠款（RECEIVABLE）。 */
public record ProjectOpeningBalanceOptionResponse(
        Long id,
        String balanceNo,
        Long projectId,
        String projectName,
        Long customerId,
        String customerCode,
        String customerName,
        Long settlementCompanyId,
        String settlementCompanyName,
        LocalDate cutoffDate,
        BigDecimal openingAmount,
        BigDecimal settledAmount,
        BigDecimal remainingAmount,
        String legacyDocNo
) {
}
