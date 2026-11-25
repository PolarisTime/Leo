package com.leo.erp.finance.openingbalance.repository;

import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalance;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalanceTypes;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceSummaryResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;

/**
 * 项目期初往来列表顶部汇总查询仓储（复用与分页列表相同的 {@link Specification}，保证筛选口径严格一致）。
 */
@Repository
public class ProjectOpeningBalanceSummaryQueryRepository {

    private final EntityManager entityManager;

    public ProjectOpeningBalanceSummaryQueryRepository(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public ProjectOpeningBalanceSummaryResponse summarize(Specification<ProjectOpeningBalance> specification) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> query = cb.createTupleQuery();
        Root<ProjectOpeningBalance> root = query.from(ProjectOpeningBalance.class);

        Predicate where = specification == null ? null : specification.toPredicate(root, query, cb);
        if (where != null) {
            query.where(where);
        }

        Predicate isConfirmed = cb.equal(root.get("status"), StatusConstants.CONFIRMED);
        Predicate isDraft = cb.equal(root.get("status"), StatusConstants.DRAFT);
        Predicate isConfirmedReceivable = cb.and(
                isConfirmed, cb.equal(root.get("balanceType"), ProjectOpeningBalanceTypes.RECEIVABLE));
        Predicate isConfirmedAdvance = cb.and(
                isConfirmed, cb.equal(root.get("balanceType"), ProjectOpeningBalanceTypes.ADVANCE));

        Expression<Long> totalCount = cb.count(root);
        Expression<Long> confirmedCount = cb.coalesce(
                cb.sum(cb.<Long>selectCase().when(isConfirmed, 1L).otherwise(0L)), 0L);
        Expression<Long> draftCount = cb.coalesce(
                cb.sum(cb.<Long>selectCase().when(isDraft, 1L).otherwise(0L)), 0L);
        Expression<BigDecimal> receivableOpening = cb.coalesce(
                cb.sum(cb.<BigDecimal>selectCase()
                        .when(isConfirmedReceivable, root.get("openingAmount"))
                        .otherwise(BigDecimal.ZERO)),
                BigDecimal.ZERO);
        Expression<BigDecimal> receivableSettled = cb.coalesce(
                cb.sum(cb.<BigDecimal>selectCase()
                        .when(isConfirmedReceivable, root.get("settledAmount"))
                        .otherwise(BigDecimal.ZERO)),
                BigDecimal.ZERO);
        Expression<BigDecimal> receivableRemaining = cb.coalesce(
                cb.sum(cb.<BigDecimal>selectCase()
                        .when(isConfirmedReceivable, root.get("remainingAmount"))
                        .otherwise(BigDecimal.ZERO)),
                BigDecimal.ZERO);
        Expression<BigDecimal> advanceOpening = cb.coalesce(
                cb.sum(cb.<BigDecimal>selectCase()
                        .when(isConfirmedAdvance, root.get("openingAmount"))
                        .otherwise(BigDecimal.ZERO)),
                BigDecimal.ZERO);

        query.multiselect(
                totalCount.alias("recordCount"),
                confirmedCount.alias("confirmedCount"),
                draftCount.alias("draftCount"),
                receivableOpening.alias("openingReceivableAmount"),
                receivableSettled.alias("openingSettledAmount"),
                receivableRemaining.alias("openingRemainingAmount"),
                advanceOpening.alias("openingAdvanceAmount")
        );

        Tuple tuple = entityManager.createQuery(query).getSingleResult();
        long records = tuple.get("recordCount", Long.class) == null ? 0L : tuple.get("recordCount", Long.class);
        long confirmed = tuple.get("confirmedCount", Long.class) == null
                ? 0L : tuple.get("confirmedCount", Long.class);
        long draft = tuple.get("draftCount", Long.class) == null ? 0L : tuple.get("draftCount", Long.class);
        BigDecimal openingReceivable = TradeItemCalculator.scaleAmount(
                tuple.get("openingReceivableAmount", BigDecimal.class));
        BigDecimal openingSettled = TradeItemCalculator.scaleAmount(
                tuple.get("openingSettledAmount", BigDecimal.class));
        BigDecimal openingRemaining = TradeItemCalculator.scaleAmount(
                tuple.get("openingRemainingAmount", BigDecimal.class));
        BigDecimal openingAdvance = TradeItemCalculator.scaleAmount(
                tuple.get("openingAdvanceAmount", BigDecimal.class));
        BigDecimal openingNetBalance = TradeItemCalculator.scaleAmount(openingRemaining.subtract(openingAdvance));

        return new ProjectOpeningBalanceSummaryResponse(
                records,
                confirmed,
                draft,
                openingReceivable,
                openingSettled,
                openingRemaining,
                openingAdvance,
                openingNetBalance
        );
    }
}
