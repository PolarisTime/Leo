package com.leo.erp.market.supplierprice.web.dto;

import tools.jackson.databind.annotation.JsonSerialize;
import com.leo.erp.common.json.NumericLongSerializer;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 已有有效报价的供应商摘要（供供应商报价表下拉排序与有价标识使用）。
 *
 * <p>仅包含未软删除价格表中存在正单价且非无货（{@code price > 0 AND price_status <> 'OUT_OF_STOCK'}）
 * 条目、且处于启用正常态（未删除且 {@code status = NORMAL}）的供应商。</p>
 */
@Schema(description = "已有有效报价的供应商摘要")
public record QuotedSupplierResponse(
        @Schema(
                description = "供应商 ID（雪花 ID，十进制字符串）",
                type = "string",
                pattern = "^[1-9]\\d{0,18}$",
                example = "1900000000000000001")
        Long supplierId,

        @Schema(description = "有效报价条目数量（单价大于 0 且非无货）", example = "24")
        @JsonSerialize(using = NumericLongSerializer.class)
        Long quotedItemCount) {
}
