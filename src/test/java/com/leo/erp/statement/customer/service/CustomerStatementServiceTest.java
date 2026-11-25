package com.leo.erp.statement.customer.service;

import com.leo.erp.common.api.PageFilter;
import com.leo.erp.common.api.PageQuery;
import com.leo.erp.common.concurrency.SourceAllocationLockService;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.master.api.ProjectQuery;
import com.leo.erp.sales.api.SalesOrderLogisticsSourceQuery;
import com.leo.erp.statement.customer.domain.entity.CustomerStatement;
import com.leo.erp.statement.customer.repository.CustomerStatementRepository;
import com.leo.erp.statement.customer.repository.CustomerStatementSummaryAggregate;
import com.leo.erp.statement.customer.repository.CustomerStatementSummaryQueryRepository;
import com.leo.erp.statement.customer.web.dto.CustomerStatementCandidateResponse;
import com.leo.erp.statement.customer.web.dto.CustomerStatementItemRequest;
import com.leo.erp.statement.customer.web.dto.CustomerStatementRequest;
import com.leo.erp.statement.customer.web.dto.CustomerStatementResponse;
import com.leo.erp.statement.service.StatementSettlementMutationGuard;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * CustomerStatementService 极端情况测试。
 * <p>
 * 聚焦子类自定义逻辑：page/summary/search/candidatePage 查询、单号唯一性校验、
 * 删除与状态变更的结算守卫、apply 的财务联动守卫。
 */
@ExtendWith(MockitoExtension.class)
class CustomerStatementServiceTest {

    @Mock
    private CustomerStatementRepository repository;

    @Mock
    private SnowflakeIdGenerator idGenerator;

    @Mock
    private CustomerStatementSummaryQueryRepository summaryQueryRepository;

    @Mock
    private CustomerStatementResponseAssembler responseAssembler;

    @Mock
    private CustomerStatementSourceService customerStatementSourceService;

    @Mock
    private CustomerStatementApplyService applyService;

    @Mock
    private SalesOrderLogisticsSourceQuery salesOrderSourceQuery;

    @Mock
    private SourceAllocationLockService sourceAllocationLockService;

    @Mock
    private StatementSettlementMutationGuard settlementMutationGuard;

    @Mock
    private ProjectQuery projectQuery;

    @Mock
    private com.leo.erp.statement.api.ProjectOpeningBalancePort projectOpeningBalancePort;

    @InjectMocks
    private CustomerStatementService service;

    private CustomerStatementRequest request() {
        return new CustomerStatementRequest(
                "CS001", null, "客户A", null, "项目A", null, null,
                LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31),
                new BigDecimal("5000"), null, null, null, null, List.of(), null, false);
    }

    // ---------- 查询 ----------

    @Test
    void candidatePage_shouldDelegate() {
        Page<CustomerStatementCandidateResponse> expected = mock(Page.class);
        when(customerStatementSourceService.candidatePage(any(), any())).thenReturn(expected);

        assertThat(service.candidatePage(mock(PageQuery.class), mock(PageFilter.class))).isSameAs(expected);
    }

    @Test
    void summary_shouldSummarize() {
        when(summaryQueryRepository.summarize(any()))
                .thenReturn(new CustomerStatementSummaryAggregate(3L, new BigDecimal("15000"),
                        new BigDecimal("5000"), new BigDecimal("10000")));

        var result = service.summary(mock(PageFilter.class));

        assertThat(result.documentCount()).isEqualTo(3);
        assertThat(result.salesAmount()).isEqualByComparingTo("15000");
        assertThat(result.closingAmount()).isEqualByComparingTo("10000");
    }

    @Test
    void summary_shouldRejectIllegalBillDirectionBeforeQuery() {
        assertThatThrownBy(() -> service.summary(mock(PageFilter.class), "紫字"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("billDirection");

        verify(summaryQueryRepository, never()).summarize(any());
    }

    @Test
    void summary_shouldNormalizeBlankBillDirectionToNoDirectionFilter() {
        when(summaryQueryRepository.summarize(any()))
                .thenReturn(new CustomerStatementSummaryAggregate(0L, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));

        var result = service.summary(mock(PageFilter.class), "   ");

        assertThat(result.documentCount()).isZero();
        verify(summaryQueryRepository).summarize(any());
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void summary_shouldApplyBillDirectionFilterToSpecification() {
        when(summaryQueryRepository.summarize(any()))
                .thenReturn(new CustomerStatementSummaryAggregate(0L, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));

        service.summary(mock(PageFilter.class), "红字");

        ArgumentCaptor<Specification<CustomerStatement>> specCaptor = ArgumentCaptor.forClass(Specification.class);
        verify(summaryQueryRepository).summarize(specCaptor.capture());

        CriteriaBuilder criteriaBuilder = mock(CriteriaBuilder.class, org.mockito.Mockito.withSettings().lenient());
        CriteriaQuery<?> query = mock(CriteriaQuery.class);
        Root<CustomerStatement> root = mock(Root.class);
        Path<Object> directionPath = mock(Path.class);
        when(criteriaBuilder.conjunction()).thenReturn(mock(Predicate.class));
        when(criteriaBuilder.isFalse(any(Expression.class))).thenReturn(mock(Predicate.class));
        when(criteriaBuilder.and(any(Predicate[].class))).thenReturn(mock(Predicate.class));
        when(criteriaBuilder.equal(any(Expression.class), any())).thenReturn(mock(Predicate.class));
        when(root.get(anyString())).thenReturn(mock(Path.class));
        when(root.get("direction")).thenReturn(directionPath);
        when(criteriaBuilder.equal(directionPath, "红字")).thenReturn(mock(Predicate.class));

        specCaptor.getValue().toPredicate(root, query, criteriaBuilder);

        verify(criteriaBuilder).equal(directionPath, "红字");
    }

    @Test
    void page_shouldRejectIllegalBillDirection() {
        assertThatThrownBy(() -> service.page(mock(PageQuery.class), mock(PageFilter.class), "紫字"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("billDirection");

        verify(repository, never()).findAll(any(Specification.class), any(Pageable.class));
    }

    @Test
    void page_shouldMapEntitiesViaAssembler() {
        PageQuery query = mock(PageQuery.class);
        when(query.toPageable("id")).thenReturn(PageRequest.of(0, 10));
        CustomerStatement entity = new CustomerStatement();
        CustomerStatementResponse response = mock(CustomerStatementResponse.class);
        when(responseAssembler.toSummaryResponse(entity)).thenReturn(response);
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(entity), PageRequest.of(0, 10), 1));

        Page<CustomerStatementResponse> result = service.page(query, mock(PageFilter.class));

        assertThat(result.getContent()).containsExactly(response);
        assertThat(result.getTotalElements()).isEqualTo(1);
    }

    @Test
    void page_shouldFillProjectNameAbbrWithSingleBatchQuery() {
        PageQuery query = mock(PageQuery.class);
        when(query.toPageable("id")).thenReturn(PageRequest.of(0, 10));
        CustomerStatement entity = new CustomerStatement();
        CustomerStatementResponse response = mock(CustomerStatementResponse.class);
        when(response.projectId()).thenReturn(20L);
        when(responseAssembler.toSummaryResponse(entity)).thenReturn(response);
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(entity), PageRequest.of(0, 10), 1));
        when(projectQuery.findActiveByIds(anyCollection())).thenReturn(Map.of(
                20L, new ProjectQuery.ProjectSnapshot(20L, "项目A", "项A", 10L, "CUST001")));

        Page<CustomerStatementResponse> result = service.page(query, mock(PageFilter.class));

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).projectNameAbbr()).isEqualTo("项A");
        assertThat(result.getTotalElements()).isEqualTo(1);
        verify(projectQuery, times(1)).findActiveByIds(anyCollection());
    }

    @Test
    void page_shouldLeaveProjectNameAbbrNullWhenProjectMissing() {
        PageQuery query = mock(PageQuery.class);
        when(query.toPageable("id")).thenReturn(PageRequest.of(0, 10));
        CustomerStatement entity = new CustomerStatement();
        CustomerStatementResponse response = mock(CustomerStatementResponse.class);
        when(response.projectId()).thenReturn(20L);
        when(responseAssembler.toSummaryResponse(entity)).thenReturn(response);
        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(entity), PageRequest.of(0, 10), 1));
        when(projectQuery.findActiveByIds(anyCollection())).thenReturn(Map.of());

        Page<CustomerStatementResponse> result = service.page(query, mock(PageFilter.class));

        assertThat(result.getContent()).containsExactly(response);
        assertThat(result.getContent().get(0).projectNameAbbr()).isNull();
        verify(projectQuery, times(1)).findActiveByIds(anyCollection());
    }

    // ---------- 单号唯一性 ----------

    @Test
    void validateCreate_shouldRejectDuplicateStatementNo() {
        when(repository.existsByStatementNoAndDeletedFlagFalse("CS001")).thenReturn(true);

        assertThatThrownBy(() -> service.validateCreate(request()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("对账单号已存在");
    }

    @Test
    void validateCreate_shouldPassWhenNoDuplicate() {
        when(repository.existsByStatementNoAndDeletedFlagFalse("CS001")).thenReturn(false);

        service.validateCreate(request()); // 不抛
    }

    @Test
    void validateUpdate_shouldRejectChangedDuplicateStatementNo() {
        CustomerStatement entity = new CustomerStatement();
        entity.setStatementNo("CS001");
        CustomerStatementRequest req = new CustomerStatementRequest(
                "CS999", null, "客户A", null, "项目A", null, null,
                LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31),
                new BigDecimal("5000"), null, null, null, null, List.of(), null, false);
        // 单号变更且重复 → 抛
        when(repository.existsByStatementNoAndDeletedFlagFalse("CS999")).thenReturn(true);

        assertThatThrownBy(() -> service.validateUpdate(entity, req))
                .isInstanceOf(BusinessException.class);
    }

    // ---------- 结算守卫 ----------

    @Test
    void beforeDelete_shouldGuardSettledAllocations() {
        CustomerStatement entity = new CustomerStatement();
        entity.setId(5L);
        doThrow(new BusinessException(com.leo.erp.common.error.ErrorCode.BUSINESS_ERROR, "已结算"))
                .when(settlementMutationGuard).assertNoSettledAllocations(any(), any(), any());

        assertThatThrownBy(() -> service.beforeDelete(entity))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void afterDelete_shouldDetachSourceReferencesOfDeletedStatement() {
        CustomerStatement entity = new CustomerStatement();
        entity.setId(5L);

        service.afterDelete(entity);

        // 软删除后解绑本单明细的来源销售订单明细引用(与 V204 同口径)
        verify(repository).detachSourceReferencesOfDeletedStatement(5L);
    }

    @Test
    void beforeStatusUpdate_shouldGuardOnReverseConfirmation() {
        CustomerStatement entity = new CustomerStatement();
        entity.setId(5L);
        doThrow(new BusinessException(com.leo.erp.common.error.ErrorCode.BUSINESS_ERROR, "已结算"))
                .when(settlementMutationGuard).assertNoSettledAllocations(any(), any(), any());

        assertThatThrownBy(() -> service.beforeStatusUpdate(
                entity, StatusConstants.CONFIRMED, StatusConstants.PENDING_CONFIRM))
                .isInstanceOf(BusinessException.class);
    }

    // ---------- apply ----------

    @Test
    void apply_shouldSkipFinancialGuardWhenCreating() {
        CustomerStatement entity = new CustomerStatement(); // status null → creating
        CustomerStatementRequest req = request();

        service.apply(entity, req);

        verify(applyService).apply(any(), any(), any());
        verify(settlementMutationGuard, org.mockito.Mockito.never())
                .assertFinancialLinkageMutationAllowed(any(), any(), anyBoolean());
    }

    @Test
    void apply_shouldGuardFinancialLinkageWhenUpdating() {
        CustomerStatement entity = new CustomerStatement();
        entity.setStatus(StatusConstants.PENDING_CONFIRM); // 非 creating
        entity.setCustomerName("客户A");
        CustomerStatementRequest req = request();

        service.apply(entity, req);

        verify(settlementMutationGuard).assertFinancialLinkageMutationAllowed(any(), any(), anyBoolean());
        verify(applyService).apply(any(), any(), any());
    }

    @Test
    void apply_shouldRejectWhenGuardBlocksUpdate() {
        CustomerStatement entity = new CustomerStatement();
        entity.setStatus(StatusConstants.PENDING_CONFIRM);
        entity.setCustomerName("客户A");
        doThrow(new BusinessException(com.leo.erp.common.error.ErrorCode.BUSINESS_ERROR, "已结算"))
                .when(settlementMutationGuard).assertFinancialLinkageMutationAllowed(any(), any(), anyBoolean());

        assertThatThrownBy(() -> service.apply(entity, request()))
                .isInstanceOf(BusinessException.class);
    }

    // ---------- 雪花 ID 边界 ----------

    @Test
    void create_shouldFailForZeroSnowflakeId() {
        // resolveCreateBusinessNo 对非正 entityId 抛
        when(idGenerator.nextId()).thenReturn(0L);

        assertThatThrownBy(() -> service.create(request()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void detail_shouldReturnNotFoundWhenAbsent() {
        when(repository.findById(1L)).thenReturn(java.util.Optional.empty());

        assertThatThrownBy(() -> service.detail(1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("客户对账单不存在");
    }

    // ---------- 显式状态断言序列（原基类内联） ----------

    @Test
    void update_shouldRejectIllegalStatusTransitionAfterApply() {
        CustomerStatement entity = new CustomerStatement();
        entity.setId(5L);
        entity.setStatementNo("CS001");
        entity.setStatus(StatusConstants.PENDING_CONFIRM);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(java.util.Optional.of(entity));
        doAnswer(invocation -> {
            entity.setStatus(StatusConstants.COMPLETED);
            return null;
        }).when(applyService).apply(any(), any(), any());

        assertThatThrownBy(() -> service.update(5L, request()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能从「待确认」变更为「已完成」");

        verify(repository, never()).save(any());
    }

    @Test
    void update_shouldRejectWritingFinalStatusThroughSave() {
        CustomerStatement entity = new CustomerStatement();
        entity.setId(5L);
        entity.setStatementNo("CS001");
        entity.setStatus(StatusConstants.PENDING_CONFIRM);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(java.util.Optional.of(entity));
        doAnswer(invocation -> {
            entity.setStatus(StatusConstants.CONFIRMED);
            return null;
        }).when(applyService).apply(any(), any(), any());

        assertThatThrownBy(() -> service.update(5L, request()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("完成态状态必须通过专用状态接口变更");

        verify(repository, never()).save(any());
    }

    @Test
    void update_shouldRejectEditInProtectedStatus() {
        CustomerStatement entity = new CustomerStatement();
        entity.setId(5L);
        entity.setStatementNo("CS001");
        entity.setStatus(StatusConstants.CONFIRMED);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(java.util.Optional.of(entity));

        assertThatThrownBy(() -> service.update(5L, request()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能编辑");

        verify(applyService, never()).apply(any(), any(), any());
        verify(repository, never()).save(any());
    }

    @Test
    void updateStatus_shouldRejectBlankStatus() {
        CustomerStatement entity = new CustomerStatement();
        entity.setId(5L);
        entity.setStatus(StatusConstants.PENDING_CONFIRM);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(java.util.Optional.of(entity));

        assertThatThrownBy(() -> service.updateStatus(5L, " "))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("状态不能为空");

        verify(sourceAllocationLockService, never()).lockDocumentSources(any(), any(), any(), any());
        verify(repository, never()).save(any());
    }

    @Test
    void updateStatus_shouldRejectIllegalTransitionOutsideTable() {
        CustomerStatement entity = new CustomerStatement();
        entity.setId(5L);
        entity.setStatus(StatusConstants.PENDING_CONFIRM);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(java.util.Optional.of(entity));

        assertThatThrownBy(() -> service.updateStatus(5L, StatusConstants.AUDITED))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能从「待确认」变更为「已审核」");

        verify(sourceAllocationLockService, never()).lockDocumentSources(any(), any(), any(), any());
        verify(settlementMutationGuard, never()).assertNoSettledAllocations(any(), any(), any());
        verify(repository, never()).save(any());
    }

    @Test
    void updateStatus_shouldLockThenSaveInOrder() {
        CustomerStatement entity = new CustomerStatement();
        entity.setId(5L);
        entity.setStatementNo("CS001");
        entity.setStatus(StatusConstants.PENDING_CONFIRM);
        when(repository.findByIdAndDeletedFlagFalse(5L)).thenReturn(java.util.Optional.of(entity));
        when(repository.save(entity)).thenReturn(entity);
        CustomerStatementResponse response = mock(CustomerStatementResponse.class);
        when(responseAssembler.toDetailResponse(entity)).thenReturn(response);

        service.updateStatus(5L, StatusConstants.CONFIRMED);

        InOrder inOrder = inOrder(sourceAllocationLockService, repository);
        inOrder.verify(sourceAllocationLockService).lockDocumentSources(any(), any(), any(), any());
        inOrder.verify(repository).save(entity);
    }

    @Test
    void detail_shouldPopulateProjectOpeningMetricsWithoutChangingPeriodFields() {
        CustomerStatement entity = new CustomerStatement();
        entity.setId(5L);
        entity.setProjectId(20L);
        when(repository.findById(5L)).thenReturn(java.util.Optional.of(entity));
        CustomerStatementResponse base = new CustomerStatementResponse(
                5L, "CS001", "C001", "客户A", 20L, "项目A", 1L, "主体A",
                LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31),
                new BigDecimal("4000.00"), new BigDecimal("1000.00"), new BigDecimal("3000.00"),
                StatusConstants.CONFIRMED, false, null, List.of(), 10L);
        when(responseAssembler.toDetailResponse(entity)).thenReturn(base);
        when(projectOpeningBalancePort.findConfirmedByProjectIds(java.util.Set.of(20L))).thenReturn(
                java.util.Map.of(20L, new com.leo.erp.statement.api.ProjectOpeningBalancePort
                        .ProjectOpeningBalanceSnapshot(
                        new BigDecimal("10000.00"), new BigDecimal("2000.00"), new BigDecimal("8000.00"))));
        CustomerStatementRepository.ProjectClosingAmountAggregate agg =
                mock(CustomerStatementRepository.ProjectClosingAmountAggregate.class);
        when(agg.getProjectId()).thenReturn(20L);
        when(agg.getClosingAmountSum()).thenReturn(new BigDecimal("5000.00"));
        when(repository.sumClosingAmountByProjectIds(java.util.Set.of(20L))).thenReturn(List.of(agg));

        CustomerStatementResponse detail = service.detail(5L);

        assertThat(detail.salesAmount()).isEqualByComparingTo("4000.00");
        assertThat(detail.receiptAmount()).isEqualByComparingTo("1000.00");
        assertThat(detail.closingAmount()).isEqualByComparingTo("3000.00");
        assertThat(detail.projectOpeningRemainingAmount()).isEqualByComparingTo("10000.00");
        assertThat(detail.projectOpeningAdvanceAmount()).isEqualByComparingTo("2000.00");
        assertThat(detail.projectOpeningNetBalance()).isEqualByComparingTo("8000.00");
        assertThat(detail.projectCumulativeDebtAmount()).isEqualByComparingTo("13000.00");
    }
}
