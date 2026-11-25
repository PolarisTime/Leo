package com.leo.erp.finance.openingbalance.domain.entity;

import com.leo.erp.common.persistence.AbstractAuditableEntity;
import com.leo.erp.common.persistence.StatusAwareEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "fm_project_opening_balance")
public class ProjectOpeningBalance extends AbstractAuditableEntity implements StatusAwareEntity {

    @Id
    private Long id;

    @Version
    private Long version;

    @Column(name = "balance_no", nullable = false, length = 64)
    private String balanceNo;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "project_name", nullable = false, length = 200)
    private String projectName;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "customer_code", length = 64)
    private String customerCode;

    @Column(name = "customer_name", nullable = false, length = 128)
    private String customerName;

    @Column(name = "settlement_company_id", nullable = false)
    private Long settlementCompanyId;

    @Column(name = "settlement_company_name", nullable = false, length = 128)
    private String settlementCompanyName;

    @Column(name = "balance_type", nullable = false, length = 16)
    private String balanceType;

    @Column(name = "cutoff_date", nullable = false)
    private LocalDate cutoffDate;

    @Column(name = "opening_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal openingAmount;

    @Column(name = "settled_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal settledAmount = BigDecimal.ZERO;

    @Column(name = "remaining_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal remainingAmount = BigDecimal.ZERO;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "confirmed_at")
    private LocalDateTime confirmedAt;

    @Column(name = "confirmed_by")
    private Long confirmedBy;

    @Column(name = "confirmed_by_name", length = 64)
    private String confirmedByName;

    @Column(name = "legacy_doc_no", length = 64)
    private String legacyDocNo;

    @Column(name = "remark", length = 255)
    private String remark;
}
