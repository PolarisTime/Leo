package com.leo.erp.sales.summary.web.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.leo.erp.common.json.UsageRateSerializer;

import java.math.BigDecimal;

/**
 * 项目销售数据汇总响应（只读，供销售订单编辑器 / 详情弹层 / 列表行展开区 / 项目资料展示）。
 *
 * <p>所有金额为元、2 位小数；所有吨位为吨、8 位小数；使用率为 4 位小数（HALF_UP），
 * 无有效合同或合同值 ≤ 0 时为 {@code null}。{@code projectId} 为雪花 ID，
 * 由既有 {@code JacksonConfig} 的 Long→String 序列化输出十进制字符串，DTO 内保持 {@link Long}。</p>
 *
 * <p>口径说明（唯一计算口径，见 {@code ProjectSalesSummaryService}）：</p>
 * <ul>
 *   <li>{@code orderAmount/orderTonnage}：项目下未删除销售订单合计（排除 {@code excludeOrderId}）+ 本次草稿值；</li>
 *   <li>{@code deliveredAmount/deliveredTonnage}：项目下「已审核」销售出库合计 − 「已审核」销售退货合计；</li>
 *   <li>{@code reconciledAmount/reconciledTonnage}：项目下未删除客户对账单明细合计（红字为负数，自然抵消）；</li>
 *   <li>{@code unreconciledAmount/unreconciledTonnage}：{@code delivered − reconciled}，<b>不 clamp 负值</b>；</li>
 *   <li>{@code openingReceivableAmount/openingSettledAmount/openingRemainingAmount/openingAdvanceAmount/openingNetBalance}：
 *       项目下已确认（CONFIRMED）的系统启用前期初欠款/预收聚合；</li>
 *   <li>{@code projectTotalDebtAmount}：项目总欠款 = {@code (openingReceivableAmount − openingAdvanceAmount) + deliveredAmount − projectAuditedReceiptAmount}
 *       （已审核收款含期初核销与系统内收款，绝不重复扣减；不 clamp 负值，负值代表客户净预收/超收）。</li>
 * </ul>
 */
public record ProjectSalesSummaryResponse(
        Long projectId,
        String projectName,
        BigDecimal orderAmount,
        BigDecimal orderTonnage,
        BigDecimal deliveredAmount,
        BigDecimal deliveredTonnage,
        BigDecimal reconciledAmount,
        BigDecimal reconciledTonnage,
        BigDecimal unreconciledAmount,
        BigDecimal unreconciledTonnage,
        boolean hasContract,
        BigDecimal contractAmount,
        BigDecimal contractTonnage,
        BigDecimal remainingAmount,
        BigDecimal remainingTonnage,
        BigDecimal exceededAmount,
        BigDecimal exceededTonnage,
        @JsonSerialize(using = UsageRateSerializer.class) BigDecimal amountUsageRate,
        @JsonSerialize(using = UsageRateSerializer.class) BigDecimal tonnageUsageRate,
        String message,
        BigDecimal openingReceivableAmount,
        BigDecimal openingSettledAmount,
        BigDecimal openingRemainingAmount,
        BigDecimal openingAdvanceAmount,
        BigDecimal openingNetBalance,
        BigDecimal projectTotalDebtAmount
) {
    /** 兼容旧二十参构造（期初相关字段默认全 0）。 */
    public ProjectSalesSummaryResponse(
            Long projectId,
            String projectName,
            BigDecimal orderAmount,
            BigDecimal orderTonnage,
            BigDecimal deliveredAmount,
            BigDecimal deliveredTonnage,
            BigDecimal reconciledAmount,
            BigDecimal reconciledTonnage,
            BigDecimal unreconciledAmount,
            BigDecimal unreconciledTonnage,
            boolean hasContract,
            BigDecimal contractAmount,
            BigDecimal contractTonnage,
            BigDecimal remainingAmount,
            BigDecimal remainingTonnage,
            BigDecimal exceededAmount,
            BigDecimal exceededTonnage,
            BigDecimal amountUsageRate,
            BigDecimal tonnageUsageRate,
            String message
    ) {
        this(
                projectId, projectName, orderAmount, orderTonnage,
                deliveredAmount, deliveredTonnage, reconciledAmount, reconciledTonnage,
                unreconciledAmount, unreconciledTonnage, hasContract,
                contractAmount, contractTonnage, remainingAmount, remainingTonnage,
                exceededAmount, exceededTonnage, amountUsageRate, tonnageUsageRate, message,
                BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2),
                BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2),
                deliveredAmount == null ? BigDecimal.ZERO.setScale(2) : deliveredAmount
        );
    }
}
