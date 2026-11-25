package com.leo.erp.finance.openingbalance.service;

import com.leo.erp.common.api.PageQuery;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.persistence.Specs;
import com.leo.erp.common.service.CrudStatusGuard;
import com.leo.erp.common.support.BusinessDocumentValidator;
import com.leo.erp.common.support.ModuleKeys;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.common.web.ResourceVersionPrecondition;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalance;
import com.leo.erp.finance.openingbalance.domain.entity.ProjectOpeningBalanceTypes;
import com.leo.erp.finance.openingbalance.repository.ProjectOpeningBalanceRepository;
import com.leo.erp.finance.openingbalance.repository.ProjectOpeningBalanceSummaryQueryRepository;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceOptionResponse;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceRequest;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceResponse;
import com.leo.erp.finance.openingbalance.web.dto.ProjectOpeningBalanceSummaryResponse;
import com.leo.erp.master.api.ProjectNameAbbrResolver;
import com.leo.erp.master.api.ProjectQuery;
import com.leo.erp.security.permission.StatusTransitionPermissionGuard;
import com.leo.erp.security.support.SecurityPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class ProjectOpeningBalanceService {

    private static final CrudStatusGuard<ProjectOpeningBalance> STATUS_GUARD =
            CrudStatusGuard.forStatusAwareEntities();
    private static final Logger log = LoggerFactory.getLogger(ProjectOpeningBalanceService.class);

    private final ProjectOpeningBalanceRepository repository;
    private final ProjectOpeningBalanceSummaryQueryRepository summaryQueryRepository;
    private final ProjectOpeningBalanceApplyService applyService;
    private final ProjectOpeningBalanceAllocationQuery allocationQuery;
    private final ProjectQuery projectQuery;
    private final SnowflakeIdGenerator idGenerator;

    public ProjectOpeningBalanceService(ProjectOpeningBalanceRepository repository,
                                        ProjectOpeningBalanceSummaryQueryRepository summaryQueryRepository,
                                        ProjectOpeningBalanceApplyService applyService,
                                        ProjectOpeningBalanceAllocationQuery allocationQuery,
                                        ProjectQuery projectQuery,
                                        SnowflakeIdGenerator idGenerator) {
        this.repository = repository;
        this.summaryQueryRepository = summaryQueryRepository;
        this.applyService = applyService;
        this.allocationQuery = allocationQuery;
        this.projectQuery = projectQuery;
        this.idGenerator = idGenerator;
    }

    @Transactional(readOnly = true)
    public Page<ProjectOpeningBalanceResponse> page(PageQuery query,
                                                    String keyword,
                                                    Long projectId,
                                                    Long customerId,
                                                    Long settlementCompanyId,
                                                    String balanceType,
                                                    String status,
                                                    LocalDate startDate,
                                                    LocalDate endDate) {
        Specification<ProjectOpeningBalance> spec = buildSpec(
                keyword, projectId, customerId, settlementCompanyId, balanceType, status, startDate, endDate);
        return ProjectNameAbbrResolver.fill(
                repository.findAll(spec, query.toPageable("id")).map(this::toResponse),
                projectQuery,
                ProjectOpeningBalanceResponse::projectId,
                ProjectOpeningBalanceResponse::withProjectNameAbbr
        );
    }

    @Transactional(readOnly = true)
    public ProjectOpeningBalanceSummaryResponse summary(String keyword,
                                                        Long projectId,
                                                        Long customerId,
                                                        Long settlementCompanyId,
                                                        String balanceType,
                                                        String status,
                                                        LocalDate startDate,
                                                        LocalDate endDate) {
        return summaryQueryRepository.summarize(buildSpec(
                keyword, projectId, customerId, settlementCompanyId, balanceType, status, startDate, endDate));
    }

    @Transactional(readOnly = true)
    public List<ProjectOpeningBalanceOptionResponse> listAllocatable(Long projectId,
                                                                     Long customerId,
                                                                     Long settlementCompanyId) {
        return repository.findAllocatable(projectId, customerId, settlementCompanyId).stream()
                .map(this::toOptionResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public ProjectOpeningBalanceResponse detail(Long id) {
        return toDetailResponse(requireActive(id));
    }

    @Transactional
    public ProjectOpeningBalanceResponse create(ProjectOpeningBalanceRequest request) {
        long entityId = idGenerator.nextId();
        String balanceNo = resolveBalanceNoForCreate(request.balanceNo(), entityId);
        if (repository.existsByBalanceNoAndDeletedFlagFalse(balanceNo)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "期初单号已存在");
        }
        ProjectOpeningBalance entity = new ProjectOpeningBalance();
        entity.setId(entityId);
        applyService.apply(entity, request, balanceNo);
        repository.save(entity);
        if (request.confirm()) {
            return updateStatus(entityId, StatusConstants.CONFIRMED);
        }
        repository.flush();
        log.info("ProjectOpeningBalance created: id={}, projectId={}, type={}",
                entityId, entity.getProjectId(), entity.getBalanceType());
        return toDetailResponse(requireActive(entityId));
    }

    @Transactional
    public ProjectOpeningBalanceResponse update(Long id, ProjectOpeningBalanceRequest request, Long expectedVersion) {
        ProjectOpeningBalance entity = requireActiveForUpdate(id);
        ResourceVersionPrecondition.verify(expectedVersion, entity.getVersion(), "项目期初往来");
        STATUS_GUARD.assertEditAllowed(entity, false);
        String balanceNo = resolveBalanceNoForUpdate(request.balanceNo(), entity.getBalanceNo());
        if (repository.existsByBalanceNoAndDeletedFlagFalseAndIdNot(balanceNo, id)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "期初单号已存在");
        }
        applyService.apply(entity, request, balanceNo);
        repository.save(entity);
        if (request.confirm()) {
            return updateStatus(id, StatusConstants.CONFIRMED);
        }
        repository.flush();
        log.info("ProjectOpeningBalance updated: id={}, projectId={}", id, entity.getProjectId());
        return toDetailResponse(requireActive(id));
    }

    @Transactional
    public ProjectOpeningBalanceResponse updateStatus(Long id, String status) {
        ProjectOpeningBalance entity = requireActiveForUpdate(id);
        String currentStatus = STATUS_GUARD.resolveStatus(entity).orElse("");
        String nextStatus = STATUS_GUARD.normalizeRequiredStatus(status);
        if (currentStatus.equals(nextStatus)) {
            return toDetailResponse(entity);
        }
        StatusTransitionPermissionGuard.requireForTransition(
                ModuleKeys.PROJECT_OPENING_BALANCE, currentStatus, nextStatus);
        STATUS_GUARD.validateStatusTransition(
                StatusConstants.OPENING_BALANCE_CONFIRM_TRANSITIONS, currentStatus, nextStatus);

        if (StatusConstants.CONFIRMED.equals(currentStatus) && StatusConstants.DRAFT.equals(nextStatus)) {
            assertUnlockAllowed(entity);
            entity.setConfirmedAt(null);
            entity.setConfirmedBy(null);
            entity.setConfirmedByName(null);
        } else if (StatusConstants.CONFIRMED.equals(nextStatus)) {
            CurrentOperator operator = resolveCurrentOperator();
            entity.setConfirmedAt(LocalDateTime.now());
            entity.setConfirmedBy(operator.id());
            entity.setConfirmedByName(operator.name());
        }

        STATUS_GUARD.writeStatus(entity, nextStatus);
        repository.save(entity);
        repository.flush();
        log.info("ProjectOpeningBalance status updated: id={}, {} -> {}", id, currentStatus, nextStatus);
        return toDetailResponse(requireActive(id));
    }

    @Transactional
    public void delete(Long id) {
        ProjectOpeningBalance entity = requireActiveForUpdate(id);
        STATUS_GUARD.assertDeleteAllowed(entity);
        if (allocationQuery.countActiveAllocationsByOpeningBalanceId(id) > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "该期初记录存在关联收款单，禁止删除");
        }
        entity.setDeletedFlag(true);
        repository.save(entity);
        log.info("ProjectOpeningBalance deleted: id={}", id);
    }

    private void assertUnlockAllowed(ProjectOpeningBalance entity) {
        if (TradeItemCalculator.safeBigDecimal(entity.getSettledAmount()).compareTo(BigDecimal.ZERO) > 0
                || allocationQuery.countAuditedAllocationsByOpeningBalanceId(entity.getId()) > 0) {
            throw new BusinessException(
                    ErrorCode.BUSINESS_ERROR,
                    "该期初记录已被已审核收款单核销，禁止反确认解锁"
            );
        }
        if (allocationQuery.countActiveAllocationsByOpeningBalanceId(entity.getId()) > 0) {
            throw new BusinessException(
                    ErrorCode.BUSINESS_ERROR,
                    "该期初记录已被草稿收款单引用，请先移除或删除关联收款单后再解锁"
            );
        }
    }

    private Specification<ProjectOpeningBalance> buildSpec(String keyword,
                                                           Long projectId,
                                                           Long customerId,
                                                           Long settlementCompanyId,
                                                           String balanceType,
                                                           String status,
                                                           LocalDate startDate,
                                                           LocalDate endDate) {
        String normalizedType = ProjectOpeningBalanceTypes.normalizeOptional(balanceType);
        String normalizedStatus = normalizeOptionalStatus(status);
        return Specs.<ProjectOpeningBalance>notDeleted()
                .and(Specs.keywordLike(keyword, "balanceNo", "projectName", "customerName", "customerCode", "legacyDocNo", "remark"))
                .and(Specs.equalValueIfPresent("projectId", projectId))
                .and(Specs.equalValueIfPresent("customerId", customerId))
                .and(Specs.equalValueIfPresent("settlementCompanyId", settlementCompanyId))
                .and(Specs.equalIfPresent("balanceType", normalizedType))
                .and(Specs.equalIfPresent("status", normalizedStatus))
                .and(Specs.betweenIfPresent("cutoffDate", startDate, endDate));
    }

    private String normalizeOptionalStatus(String status) {
        String code = StatusConstants.toCode(status);
        if (code == null) {
            return null;
        }
        if (!StatusConstants.ALLOWED_OPENING_BALANCE_STATUS.contains(code)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "项目期初状态不合法，仅支持 DRAFT 或 CONFIRMED");
        }
        return code;
    }

    private String resolveBalanceNoForCreate(String requested, long entityId) {
        String trimmed = BusinessDocumentValidator.trimToNull(requested);
        return trimmed != null ? trimmed : "OB-" + entityId;
    }

    private String resolveBalanceNoForUpdate(String requested, String currentBalanceNo) {
        String trimmed = BusinessDocumentValidator.trimToNull(requested);
        return trimmed != null ? trimmed : currentBalanceNo;
    }

    private ProjectOpeningBalance requireActive(Long id) {
        return repository.findByIdAndDeletedFlagFalse(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "项目期初往来记录不存在"));
    }

    private ProjectOpeningBalance requireActiveForUpdate(Long id) {
        return repository.findByIdAndDeletedFlagFalseForSettlementUpdate(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "项目期初往来记录不存在"));
    }

    private ProjectOpeningBalanceResponse toDetailResponse(ProjectOpeningBalance entity) {
        return ProjectNameAbbrResolver.fillOne(
                toResponse(entity),
                projectQuery,
                ProjectOpeningBalanceResponse::projectId,
                ProjectOpeningBalanceResponse::withProjectNameAbbr
        );
    }

    private ProjectOpeningBalanceResponse toResponse(ProjectOpeningBalance entity) {
        return new ProjectOpeningBalanceResponse(
                entity.getId(),
                entity.getBalanceNo(),
                entity.getProjectId(),
                entity.getProjectName(),
                null,
                entity.getCustomerId(),
                entity.getCustomerCode(),
                entity.getCustomerName(),
                entity.getSettlementCompanyId(),
                entity.getSettlementCompanyName(),
                entity.getBalanceType(),
                entity.getCutoffDate(),
                TradeItemCalculator.scaleAmount(entity.getOpeningAmount()),
                TradeItemCalculator.scaleAmount(entity.getSettledAmount()),
                TradeItemCalculator.scaleAmount(entity.getRemainingAmount()),
                entity.getStatus(),
                entity.getConfirmedAt(),
                entity.getConfirmedBy(),
                entity.getConfirmedByName(),
                entity.getLegacyDocNo(),
                entity.getRemark(),
                entity.getCreatedAt(),
                entity.getUpdatedAt(),
                entity.getVersion()
        );
    }

    private ProjectOpeningBalanceOptionResponse toOptionResponse(ProjectOpeningBalance entity) {
        return new ProjectOpeningBalanceOptionResponse(
                entity.getId(),
                entity.getBalanceNo(),
                entity.getProjectId(),
                entity.getProjectName(),
                entity.getCustomerId(),
                entity.getCustomerCode(),
                entity.getCustomerName(),
                entity.getSettlementCompanyId(),
                entity.getSettlementCompanyName(),
                entity.getCutoffDate(),
                TradeItemCalculator.scaleAmount(entity.getOpeningAmount()),
                TradeItemCalculator.scaleAmount(entity.getSettledAmount()),
                TradeItemCalculator.scaleAmount(entity.getRemainingAmount()),
                entity.getLegacyDocNo()
        );
    }

    private CurrentOperator resolveCurrentOperator() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof SecurityPrincipal principal) {
            return new CurrentOperator(principal.id(), principal.username());
        }
        return new CurrentOperator(0L, "system");
    }

    private record CurrentOperator(Long id, String name) {
    }
}
