package com.leo.erp.finance.openingbalance.service;

import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalance;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalanceTypes;
import com.leo.erp.finance.openingbalance.repository.ProjectOpeningBalanceRepository;
import com.leo.erp.finance.openingbalance.repository.ProjectOpeningBalanceSummaryQueryRepository;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceRequest;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceResponse;
import com.leo.erp.master.api.CustomerQuery;
import com.leo.erp.master.api.ProjectQuery;
import com.leo.erp.system.company.api.CompanySettingQuery;
import com.leo.erp.system.company.api.SettlementCompanySnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectOpeningBalanceServiceTest {

    private static final long ID = 9001L;
    private static final long PROJECT_ID = 101L;
    private static final long CUSTOMER_ID = 201L;
    private static final long COMPANY_ID = 301L;

    @Mock
    private ProjectOpeningBalanceRepository repository;
    @Mock
    private ProjectOpeningBalanceSummaryQueryRepository summaryQueryRepository;
    @Mock
    private ProjectOpeningBalanceAllocationQuery allocationQuery;
    @Mock
    private ProjectQuery projectQuery;
    @Mock
    private CustomerQuery customerQuery;
    @Mock
    private CompanySettingQuery companySettingQuery;
    @Mock
    private SnowflakeIdGenerator idGenerator;

    private ProjectOpeningBalanceService service;

    @BeforeEach
    void setUp() {
        ProjectOpeningBalanceApplyService applyService = new ProjectOpeningBalanceApplyService(
                projectQuery, customerQuery, companySettingQuery);
        service = new ProjectOpeningBalanceService(
                repository, summaryQueryRepository, applyService, allocationQuery, projectQuery, idGenerator);
    }

    private void stubActiveProjectChain() {
        when(projectQuery.findActiveById(PROJECT_ID)).thenReturn(Optional.of(
                new ProjectQuery.ProjectSnapshot(
                        PROJECT_ID, "测试项目A", "项目A", CUSTOMER_ID, "C001", COMPANY_ID, "主体A")));
        when(customerQuery.findActiveById(CUSTOMER_ID)).thenReturn(Optional.of(
                new CustomerQuery.CustomerSnapshot(CUSTOMER_ID, "C001", "测试客户A", "测试项目A")));
        when(companySettingQuery.findSettlementCompanySnapshot(COMPANY_ID)).thenReturn(Optional.of(
                new SettlementCompanySnapshot(COMPANY_ID, "主体A")));
    }

    private ProjectOpeningBalance draftEntity(String balanceType, String amount) {
        ProjectOpeningBalance entity = new ProjectOpeningBalance();
        entity.setId(ID);
        entity.setVersion(1L);
        entity.setBalanceNo("OB-9001");
        entity.setProjectId(PROJECT_ID);
        entity.setProjectName("测试项目A");
        entity.setCustomerId(CUSTOMER_ID);
        entity.setCustomerCode("C001");
        entity.setCustomerName("测试客户A");
        entity.setSettlementCompanyId(COMPANY_ID);
        entity.setSettlementCompanyName("主体A");
        entity.setBalanceType(balanceType);
        entity.setCutoffDate(LocalDate.of(2025, 12, 31));
        entity.setOpeningAmount(new BigDecimal(amount));
        entity.setSettledAmount(BigDecimal.ZERO.setScale(2));
        entity.setRemainingAmount(ProjectOpeningBalanceTypes.isReceivable(balanceType)
                ? new BigDecimal(amount)
                : BigDecimal.ZERO.setScale(2));
        entity.setStatus(StatusConstants.DRAFT);
        return entity;
    }

    @Test
    void create_receivableDraft_setsRemainingEqualToOpeningAmount() {
        stubActiveProjectChain();
        when(idGenerator.nextId()).thenReturn(ID);
        when(repository.existsByBalanceNoAndDeletedFlagFalse("OB-9001")).thenReturn(false);
        final ProjectOpeningBalance[] holder = new ProjectOpeningBalance[1];
        when(repository.save(any())).thenAnswer(invocation -> {
            holder[0] = invocation.getArgument(0);
            return holder[0];
        });
        when(repository.findByIdAndDeletedFlagFalse(ID)).thenAnswer(invocation -> Optional.ofNullable(holder[0]));

        ProjectOpeningBalanceRequest request = new ProjectOpeningBalanceRequest(
                null, PROJECT_ID, "RECEIVABLE", LocalDate.of(2025, 12, 31),
                new BigDecimal("125000.50"), "OLD-2025-01", "历史对账函", false);

        ProjectOpeningBalanceResponse response = service.create(request);

        assertThat(response.balanceNo()).isEqualTo("OB-9001");
        assertThat(response.balanceType()).isEqualTo("RECEIVABLE");
        assertThat(response.status()).isEqualTo(StatusConstants.DRAFT);
        assertThat(response.openingAmount()).isEqualByComparingTo("125000.50");
        assertThat(response.settledAmount()).isEqualByComparingTo("0.00");
        assertThat(response.remainingAmount()).isEqualByComparingTo("125000.50");
        assertThat(response.customerId()).isEqualTo(CUSTOMER_ID);
        assertThat(response.settlementCompanyId()).isEqualTo(COMPANY_ID);
    }

    @Test
    void create_advanceDraft_keepsRemainingZero() {
        stubActiveProjectChain();
        when(idGenerator.nextId()).thenReturn(ID);
        when(repository.existsByBalanceNoAndDeletedFlagFalse("OB-ADV-1")).thenReturn(false);
        final ProjectOpeningBalance[] holder = new ProjectOpeningBalance[1];
        when(repository.save(any())).thenAnswer(invocation -> {
            holder[0] = invocation.getArgument(0);
            return holder[0];
        });
        when(repository.findByIdAndDeletedFlagFalse(ID)).thenAnswer(invocation -> Optional.ofNullable(holder[0]));

        ProjectOpeningBalanceRequest request = new ProjectOpeningBalanceRequest(
                "OB-ADV-1", PROJECT_ID, "ADVANCE", LocalDate.of(2025, 12, 31),
                new BigDecimal("30000.00"), null, "启用前预收", false);

        ProjectOpeningBalanceResponse response = service.create(request);

        assertThat(response.balanceType()).isEqualTo("ADVANCE");
        assertThat(response.openingAmount()).isEqualByComparingTo("30000.00");
        assertThat(response.remainingAmount()).isEqualByComparingTo("0.00");
    }

    @Test
    void update_rejectsStaleVersionWithPreconditionFailed() {
        ProjectOpeningBalance entity = draftEntity("RECEIVABLE", "1000.00");
        entity.setVersion(5L);
        when(repository.findByIdAndDeletedFlagFalseForSettlementUpdate(ID)).thenReturn(Optional.of(entity));

        ProjectOpeningBalanceRequest request = new ProjectOpeningBalanceRequest(
                "OB-9001", PROJECT_ID, "RECEIVABLE", LocalDate.of(2025, 12, 31),
                new BigDecimal("2000.00"), null, null, false);

        assertThatThrownBy(() -> service.update(ID, request, 4L))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.PRECONDITION_FAILED);
        verify(repository, never()).save(any());
    }

    @Test
    void update_rejectsConfirmedRecord() {
        ProjectOpeningBalance entity = draftEntity("RECEIVABLE", "1000.00");
        entity.setStatus(StatusConstants.CONFIRMED);
        when(repository.findByIdAndDeletedFlagFalseForSettlementUpdate(ID)).thenReturn(Optional.of(entity));

        ProjectOpeningBalanceRequest request = new ProjectOpeningBalanceRequest(
                "OB-9001", PROJECT_ID, "RECEIVABLE", LocalDate.of(2025, 12, 31),
                new BigDecimal("2000.00"), null, null, false);

        assertThatThrownBy(() -> service.update(ID, request, 1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已确认");
        verify(repository, never()).save(any());
    }

    @Test
    void updateStatus_confirmAndUnlockWhenUnallocated() {
        ProjectOpeningBalance entity = draftEntity("RECEIVABLE", "50000.00");
        when(repository.findByIdAndDeletedFlagFalseForSettlementUpdate(ID)).thenReturn(Optional.of(entity));
        when(repository.findByIdAndDeletedFlagFalse(ID)).thenReturn(Optional.of(entity));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        ProjectOpeningBalanceResponse confirmed = service.updateStatus(ID, StatusConstants.CONFIRMED);
        assertThat(confirmed.status()).isEqualTo(StatusConstants.CONFIRMED);
        assertThat(confirmed.confirmedAt()).isNotNull();

        when(allocationQuery.countAuditedAllocationsByOpeningBalanceId(ID)).thenReturn(0L);
        when(allocationQuery.countActiveAllocationsByOpeningBalanceId(ID)).thenReturn(0L);

        ProjectOpeningBalanceResponse unlocked = service.updateStatus(ID, StatusConstants.DRAFT);
        assertThat(unlocked.status()).isEqualTo(StatusConstants.DRAFT);
        assertThat(unlocked.confirmedAt()).isNull();
    }

    @Test
    void updateStatus_blocksUnlockWhenAlreadySettledByReceipt() {
        ProjectOpeningBalance entity = draftEntity("RECEIVABLE", "50000.00");
        entity.setStatus(StatusConstants.CONFIRMED);
        entity.setSettledAmount(new BigDecimal("10000.00"));
        entity.setRemainingAmount(new BigDecimal("40000.00"));
        when(repository.findByIdAndDeletedFlagFalseForSettlementUpdate(ID)).thenReturn(Optional.of(entity));

        assertThatThrownBy(() -> service.updateStatus(ID, StatusConstants.DRAFT))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已被已审核收款单核销，禁止反确认解锁");
        verify(repository, never()).save(any());
    }

    @Test
    void updateStatus_blocksUnlockWhenReferencedByDraftReceipt() {
        ProjectOpeningBalance entity = draftEntity("RECEIVABLE", "50000.00");
        entity.setStatus(StatusConstants.CONFIRMED);
        when(repository.findByIdAndDeletedFlagFalseForSettlementUpdate(ID)).thenReturn(Optional.of(entity));
        when(allocationQuery.countAuditedAllocationsByOpeningBalanceId(ID)).thenReturn(0L);
        when(allocationQuery.countActiveAllocationsByOpeningBalanceId(ID)).thenReturn(1L);

        assertThatThrownBy(() -> service.updateStatus(ID, StatusConstants.DRAFT))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已被草稿收款单引用");
        verify(repository, never()).save(any());
    }

    @Test
    void delete_rejectsConfirmedAndSoftDeletesDraft() {
        ProjectOpeningBalance confirmed = draftEntity("RECEIVABLE", "1000.00");
        confirmed.setStatus(StatusConstants.CONFIRMED);
        when(repository.findByIdAndDeletedFlagFalseForSettlementUpdate(ID)).thenReturn(Optional.of(confirmed));

        assertThatThrownBy(() -> service.delete(ID))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已确认");

        ProjectOpeningBalance draft = draftEntity("RECEIVABLE", "1000.00");
        when(repository.findByIdAndDeletedFlagFalseForSettlementUpdate(ID)).thenReturn(Optional.of(draft));
        when(allocationQuery.countActiveAllocationsByOpeningBalanceId(ID)).thenReturn(0L);

        service.delete(ID);
        assertThat(draft.isDeletedFlag()).isTrue();
        verify(repository).save(draft);
    }
}
