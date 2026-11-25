package com.leo.erp.finance.openingbalance.repository;

import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalance;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ProjectOpeningBalanceRepository extends JpaRepository<ProjectOpeningBalance, Long>,
        JpaSpecificationExecutor<ProjectOpeningBalance> {

    boolean existsByBalanceNoAndDeletedFlagFalse(String balanceNo);

    boolean existsByBalanceNoAndDeletedFlagFalseAndIdNot(String balanceNo, Long id);

    Optional<ProjectOpeningBalance> findByIdAndDeletedFlagFalse(Long id);

    List<ProjectOpeningBalance> findByIdInAndDeletedFlagFalse(Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select balance
            from ProjectOpeningBalance balance
            where balance.id = :id
              and balance.deletedFlag = false
            """)
    Optional<ProjectOpeningBalance> findByIdAndDeletedFlagFalseForSettlementUpdate(@Param("id") Long id);

    /**
     * 查询可被收款单核销的项目期初欠款候选清单：
     * 仅未删除、已确认、方向为 RECEIVABLE 且剩余待核销金额 > 0 的记录。
     */
    @Query("""
            select balance
            from ProjectOpeningBalance balance
            where balance.deletedFlag = false
              and balance.status = 'CONFIRMED'
              and balance.balanceType = 'RECEIVABLE'
              and balance.remainingAmount > 0
              and (:projectId is null or balance.projectId = :projectId)
              and (:customerId is null or balance.customerId = :customerId)
              and (:settlementCompanyId is null or balance.settlementCompanyId = :settlementCompanyId)
            order by balance.cutoffDate asc, balance.id asc
            """)
    List<ProjectOpeningBalance> findAllocatable(@Param("projectId") Long projectId,
                                                @Param("customerId") Long customerId,
                                                @Param("settlementCompanyId") Long settlementCompanyId);

    /**
     * 批量按项目聚合已确认期初往来（单次 IN 查询，避免 N+1）。
     */
    @Query("""
            select balance.projectId as projectId,
                   coalesce(sum(case when balance.balanceType = 'RECEIVABLE' then balance.openingAmount else 0 end), 0) as openingReceivableAmount,
                   coalesce(sum(case when balance.balanceType = 'RECEIVABLE' then balance.settledAmount else 0 end), 0) as openingSettledAmount,
                   coalesce(sum(case when balance.balanceType = 'RECEIVABLE' then balance.remainingAmount else 0 end), 0) as openingRemainingAmount,
                   coalesce(sum(case when balance.balanceType = 'ADVANCE' then balance.openingAmount else 0 end), 0) as openingAdvanceAmount
            from ProjectOpeningBalance balance
            where balance.deletedFlag = false
              and balance.status = 'CONFIRMED'
              and balance.projectId in :projectIds
            group by balance.projectId
            """)
    List<ProjectConfirmedOpeningAggregate> aggregateConfirmedByProjectIds(
            @Param("projectIds") Collection<Long> projectIds
    );

    interface ProjectConfirmedOpeningAggregate {
        Long getProjectId();

        BigDecimal getOpeningReceivableAmount();

        BigDecimal getOpeningSettledAmount();

        BigDecimal getOpeningRemainingAmount();

        BigDecimal getOpeningAdvanceAmount();
    }
}
