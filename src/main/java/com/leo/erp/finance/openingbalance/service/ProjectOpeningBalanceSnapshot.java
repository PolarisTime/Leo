package com.leo.erp.finance.openingbalance.service;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 项目期初往来只读快照（供收款核销校验与响应装配消费）。 */
public record ProjectOpeningBalanceSnapshot(
        Long id,
        String balanceNo,
        Long projectId,
        String projectName,
        Long customerId,
        String customerCode,
        String customerName,
        Long settlementCompanyId,
        String settlementCompanyName,
        String balanceType,
        LocalDate cutoffDate,
        BigDecimal openingAmount,
        BigDecimal settledAmount,
        BigDecimal remainingAmount,
        String status,
        String legacyDocNo
) {
}
