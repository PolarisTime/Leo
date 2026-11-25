package com.leo.erp.finance.openingbalance.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 项目期初往来响应；雪花 ID 由全局 Jackson 配置输出为十进制字符串。 */
public record ProjectOpeningBalanceResponse(
        Long id,
        String balanceNo,
        Long projectId,
        String projectName,
        String projectNameAbbr,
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
        LocalDateTime confirmedAt,
        Long confirmedBy,
        String confirmedByName,
        String legacyDocNo,
        String remark,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        Long version
) {
    /** 批量回填项目简称（供 {@code ProjectNameAbbrResolver} 使用）。 */
    public static ProjectOpeningBalanceResponse withProjectNameAbbr(ProjectOpeningBalanceResponse source,
                                                                    String projectNameAbbr) {
        return new ProjectOpeningBalanceResponse(
                source.id(),
                source.balanceNo(),
                source.projectId(),
                source.projectName(),
                projectNameAbbr,
                source.customerId(),
                source.customerCode(),
                source.customerName(),
                source.settlementCompanyId(),
                source.settlementCompanyName(),
                source.balanceType(),
                source.cutoffDate(),
                source.openingAmount(),
                source.settledAmount(),
                source.remainingAmount(),
                source.status(),
                source.confirmedAt(),
                source.confirmedBy(),
                source.confirmedByName(),
                source.legacyDocNo(),
                source.remark(),
                source.createdAt(),
                source.updatedAt(),
                source.version()
        );
    }
}
