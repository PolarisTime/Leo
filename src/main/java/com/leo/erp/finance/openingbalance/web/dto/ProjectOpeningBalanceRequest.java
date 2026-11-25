package com.leo.erp.finance.openingbalance.web.dto;

import com.leo.erp.common.support.ValidationMessages;
import com.leo.erp.common.validation.SnowflakeId;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ProjectOpeningBalanceRequest(
        @Size(max = 64, message = "期初单号长度不能超过64个字符")
        String balanceNo,
        @NotNull(message = "项目不能为空")
        @SnowflakeId
        @Schema(type = "string", pattern = "^[1-9]\\d{0,18}$", example = "1850000000000000001")
        Long projectId,
        @NotBlank(message = "期初方向不能为空")
        String balanceType,
        @NotNull(message = "截止日期不能为空")
        LocalDate cutoffDate,
        @NotNull(message = "期初金额不能为空")
        @DecimalMin(value = "0.00", inclusive = false, message = ValidationMessages.AMOUNT_POSITIVE)
        @Digits(integer = 12, fraction = 2, message = ValidationMessages.AMOUNT_PRECISION)
        BigDecimal openingAmount,
        @Size(max = 64, message = "历史单据/对账函号长度不能超过64个字符")
        String legacyDocNo,
        @Size(max = 255, message = "备注长度不能超过255个字符")
        String remark,
        boolean confirm
) {
}
