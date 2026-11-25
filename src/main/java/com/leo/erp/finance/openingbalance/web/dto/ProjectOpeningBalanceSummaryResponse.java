package com.leo.erp.finance.openingbalance.web.dto;

import java.math.BigDecimal;

/** 项目期初往来列表顶部汇总（独立于分页；金额字段仅统计已确认生效记录）。 */
public record ProjectOpeningBalanceSummaryResponse(
        long recordCount,
        long confirmedCount,
        long draftCount,
        BigDecimal openingReceivableAmount,
        BigDecimal openingSettledAmount,
        BigDecimal openingRemainingAmount,
        BigDecimal openingAdvanceAmount,
        BigDecimal openingNetBalance
) {
}
