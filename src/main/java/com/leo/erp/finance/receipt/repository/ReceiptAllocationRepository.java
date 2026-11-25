package com.leo.erp.finance.receipt.repository;

import com.leo.erp.finance.receipt.domain.entity.ReceiptAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;

public interface ReceiptAllocationRepository extends JpaRepository<ReceiptAllocation, Long> {

    @Query("""
            select coalesce(sum(allocation.allocatedAmount), 0)
            from ReceiptAllocation allocation
            join allocation.receipt receipt
            where receipt.deletedFlag = false
              and receipt.status = :status
              and allocation.sourceCustomerStatementId = :statementId
            """)
    BigDecimal sumAllocatedAmountBySourceStatementIdAndReceiptStatus(@Param("statementId") Long statementId,
                                                                     @Param("status") String status);

    @Query("""
            select coalesce(sum(allocation.allocatedAmount), 0)
            from ReceiptAllocation allocation
            join allocation.receipt receipt
            where receipt.deletedFlag = false
              and receipt.status = :status
              and allocation.sourceCustomerStatementId = :statementId
              and (:currentReceiptId is null or receipt.id <> :currentReceiptId)
            """)
    BigDecimal sumAllocatedAmountBySourceStatementIdAndReceiptStatusExcludingReceiptId(@Param("statementId") Long statementId,
                                                                                        @Param("status") String status,
                                                                                        @Param("currentReceiptId") Long currentReceiptId);

    @Query("""
            select count(allocation.id)
            from ReceiptAllocation allocation
            join allocation.receipt receipt
            where receipt.deletedFlag = false
              and receipt.status = :status
              and allocation.sourceCustomerStatementId in :statementIds
            """)
    long countBySourceStatementIdsAndReceiptStatus(@Param("statementIds") Collection<Long> statementIds,
                                                   @Param("status") String status);

    @Query("""
            select count(allocation.id)
            from ReceiptAllocation allocation
            join allocation.receipt receipt
            where receipt.deletedFlag = false
              and receipt.status = :status
              and allocation.sourceCustomerStatementId = :statementId
            """)
    long countSettledAllocationsByStatementIdAndStatus(@Param("statementId") Long statementId,
                                                        @Param("status") String status);

    @Query("""
            select coalesce(sum(allocation.allocatedAmount), 0)
            from ReceiptAllocation allocation
            join allocation.receipt receipt
            where receipt.deletedFlag = false
              and receipt.status = :status
              and allocation.sourceOpeningBalanceId = :openingBalanceId
            """)
    BigDecimal sumAllocatedAmountBySourceOpeningBalanceIdAndReceiptStatus(
            @Param("openingBalanceId") Long openingBalanceId,
            @Param("status") String status);

    @Query("""
            select coalesce(sum(allocation.allocatedAmount), 0)
            from ReceiptAllocation allocation
            join allocation.receipt receipt
            where receipt.deletedFlag = false
              and receipt.status = :status
              and allocation.sourceOpeningBalanceId = :openingBalanceId
              and (:currentReceiptId is null or receipt.id <> :currentReceiptId)
            """)
    BigDecimal sumAllocatedAmountBySourceOpeningBalanceIdAndReceiptStatusExcludingReceiptId(
            @Param("openingBalanceId") Long openingBalanceId,
            @Param("status") String status,
            @Param("currentReceiptId") Long currentReceiptId);

    @Query("""
            select count(allocation.id)
            from ReceiptAllocation allocation
            join allocation.receipt receipt
            where receipt.deletedFlag = false
              and allocation.sourceOpeningBalanceId = :openingBalanceId
            """)
    long countActiveAllocationsBySourceOpeningBalanceId(@Param("openingBalanceId") Long openingBalanceId);

    @Query("""
            select count(allocation.id)
            from ReceiptAllocation allocation
            join allocation.receipt receipt
            where receipt.deletedFlag = false
              and receipt.status = :status
              and allocation.sourceOpeningBalanceId = :openingBalanceId
            """)
    long countBySourceOpeningBalanceIdAndReceiptStatus(@Param("openingBalanceId") Long openingBalanceId,
                                                       @Param("status") String status);
}
