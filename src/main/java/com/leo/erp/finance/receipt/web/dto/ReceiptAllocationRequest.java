package com.leo.erp.finance.receipt.web.dto;

import com.leo.erp.common.validation.SnowflakeId;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record ReceiptAllocationRequest(
        @SnowflakeId Long id,
        @SnowflakeId Long sourceCustomerStatementId,
        @SnowflakeId Long sourceOpeningBalanceId,
        @NotNull(message = "核销金额不能为空")
        @DecimalMin(value = "0.00", message = "核销金额不能小于0")
        @Digits(integer = 12, fraction = 2, message = "核销金额整数位不能超过12位，小数位不能超过2位")
        BigDecimal allocatedAmount
) {
    /** 兼容旧三参构造（仅关联客户对账单）。 */
    public ReceiptAllocationRequest(Long id, Long sourceCustomerStatementId, BigDecimal allocatedAmount) {
        this(id, sourceCustomerStatementId, null, allocatedAmount);
    }
}
