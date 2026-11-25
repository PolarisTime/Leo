package com.leo.erp.sales.api;

import java.math.BigDecimal;

/**
 * 项目级期初往来与已审核客户收款聚合只读端口。
 *
 * <p>销售侧「项目销售汇总」需要展示项目的期初欠款/预收及总欠款口径，
 * 而期初往来与收款单属于 {@code finance} 模块。按既有的依赖倒置模式
 * （同 {@link ProjectReconciledMetricsQuery}）：接口声明在 {@code sales.api}，
 * 实现在 {@code finance.openingbalance}，确保顶层模块依赖图保持无环。</p>
 */
public interface ProjectOpeningBalanceMetricsQuery {

    /**
     * 查询单个项目的已确认期初往来汇总与项目级已审核客户收款总额。
     *
     * @param projectId 项目 ID；{@code null} 或非正数时直接返回 {@link ProjectOpeningBalanceMetrics#ZERO}
     * @return 聚合快照；无数据时返回全 0 快照，实现不得返回 {@code null}
     */
    ProjectOpeningBalanceMetrics findByProjectId(Long projectId);

    /**
     * 项目级期初与收款聚合快照（全部金额为元，2 位小数）。
     *
     * @param openingReceivableAmount     已确认期初欠款总额（RECEIVABLE）
     * @param openingSettledAmount        期初欠款已核销总额
     * @param openingRemainingAmount      期初剩余欠款（openingReceivableAmount - openingSettledAmount）
     * @param openingAdvanceAmount        已确认期初预收总额（ADVANCE）
     * @param openingNetBalance           期初净欠款（openingRemainingAmount - openingAdvanceAmount，可为负）
     * @param projectAuditedReceiptAmount 项目下未删除已审核客户收款总额
     */
    record ProjectOpeningBalanceMetrics(
            BigDecimal openingReceivableAmount,
            BigDecimal openingSettledAmount,
            BigDecimal openingRemainingAmount,
            BigDecimal openingAdvanceAmount,
            BigDecimal openingNetBalance,
            BigDecimal projectAuditedReceiptAmount
    ) {
        public static final ProjectOpeningBalanceMetrics ZERO = new ProjectOpeningBalanceMetrics(
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO
        );
    }
}
