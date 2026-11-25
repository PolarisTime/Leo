package com.leo.erp.finance.openingbalance.service;

import java.math.BigDecimal;

/**
 * 期初往来对收款核销数据的只读查询端口。
 *
 * <p>由 {@code finance.receipt} 实现，使 {@code finance.openingbalance} 与 {@code finance.receipt}
 * 之间保持单向依赖（receipt → openingbalance），不引入子包环依赖。</p>
 */
public interface ProjectOpeningBalanceAllocationQuery {

    /** 统计某期初记录在已审核收款单中的累计核销金额。 */
    BigDecimal sumAuditedAllocatedAmountByOpeningBalanceId(Long openingBalanceId);

    /** 统计某期初记录被未删除收款单（含草稿与已审核）引用的核销明细行数。 */
    long countActiveAllocationsByOpeningBalanceId(Long openingBalanceId);

    /** 统计某期初记录被已审核收款单引用的核销明细行数。 */
    long countAuditedAllocationsByOpeningBalanceId(Long openingBalanceId);

    /** 统计某项目下未删除、已审核的客户收款总额（供项目销售汇总计算项目总欠款）。 */
    BigDecimal sumAuditedCustomerReceiptAmountByProjectId(Long projectId);
}
