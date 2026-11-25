package com.leo.erp.statement.api;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;

/**
 * 客户对账单消费的项目期初往来只读端口（批量查询，避免列表页 N+1）。
 *
 * <p>声明在 {@code statement.api}、实现在 {@code finance.openingbalance}，
 * 避免 {@code statement} 反向依赖 {@code finance}。</p>
 */
public interface ProjectOpeningBalancePort {

    /**
     * 批量查询指定项目集合的已确认期初往来汇总。
     *
     * @param projectIds 项目 ID 集合（允许为空或包含 null）
     * @return projectId → 期初快照映射；无期初记录的项目可省略或返回 {@link ProjectOpeningBalanceSnapshot#ZERO}
     */
    Map<Long, ProjectOpeningBalanceSnapshot> findConfirmedByProjectIds(Collection<Long> projectIds);

    /**
     * 单个项目的已确认期初往来快照（全部金额为元，2 位小数）。
     *
     * @param openingRemainingAmount 期初剩余欠款（已确认 RECEIVABLE 的 remaining_amount 合计）
     * @param openingAdvanceAmount   期初预收款（已确认 ADVANCE 的 opening_amount 合计）
     * @param openingNetBalance      期初净欠款（openingRemainingAmount - openingAdvanceAmount，可为负）
     */
    record ProjectOpeningBalanceSnapshot(
            BigDecimal openingRemainingAmount,
            BigDecimal openingAdvanceAmount,
            BigDecimal openingNetBalance
    ) {
        public static final ProjectOpeningBalanceSnapshot ZERO = new ProjectOpeningBalanceSnapshot(
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO
        );
    }
}
