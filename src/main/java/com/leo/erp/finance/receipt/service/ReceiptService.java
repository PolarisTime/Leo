package com.leo.erp.finance.receipt.service;

import com.leo.erp.common.support.ModuleKeys;
import com.leo.erp.security.permission.StatusTransitionPermissionGuard;
import com.leo.erp.common.support.ValidationMessages;
import com.leo.erp.common.api.PageFilter;
import com.leo.erp.common.api.PageQuery;
import com.leo.erp.common.concurrency.SourceAllocationLockService;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.persistence.Specs;
import com.leo.erp.common.service.CrudStatusGuard;
import com.leo.erp.common.service.CrudVisibilityPolicy;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.common.support.StatusTransition;
import com.leo.erp.common.web.ResourceVersionPrecondition;
import com.leo.erp.finance.receipt.domain.entity.Receipt;
import com.leo.erp.finance.receipt.domain.entity.ReceiptPurposes;
import com.leo.erp.finance.receipt.domain.entity.ReceiptAllocation;
import com.leo.erp.finance.receipt.mapper.ReceiptMapper;
import com.leo.erp.finance.receipt.repository.ReceiptRepository;
import com.leo.erp.finance.receipt.web.dto.ReceiptAllocationRequest;
import com.leo.erp.finance.receipt.web.dto.ReceiptRequest;
import com.leo.erp.finance.receipt.web.dto.ReceiptResponse;
import com.leo.erp.finance.common.service.SupplierPrepaymentBalanceService;
import com.leo.erp.system.company.api.SettlementAccountSnapshot;
import com.leo.erp.system.company.api.CompanySettingQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Service
public class ReceiptService {

    private static final CrudStatusGuard<Receipt> STATUS_GUARD = CrudStatusGuard.forStatusAwareEntities();
    private static final CrudVisibilityPolicy VISIBILITY_POLICY = new CrudVisibilityPolicy();
    private static final Logger log = LoggerFactory.getLogger(ReceiptService.class);

    private final SnowflakeIdGenerator idGenerator;
    private final ReceiptRepository receiptRepository;
    private final ReceiptMapper receiptMapper;
    private final ReceiptApplyService applyService;
    private final ReceiptAllocationService receiptAllocationService;
    private final ReceiptAllocationResponseAssembler allocationResponseAssembler;
    private final ReceiptSettlementSyncService settlementSyncService;
    private final SourceAllocationLockService sourceAllocationLockService;
    private final SupplierPrepaymentBalanceService supplierPrepaymentBalanceService;
    private final CompanySettingQuery companySettingService;

    @Autowired
    public ReceiptService(ReceiptRepository receiptRepository,
                          SnowflakeIdGenerator snowflakeIdGenerator,
                          ReceiptMapper receiptMapper,
                          ReceiptApplyService applyService,
                          ReceiptAllocationService receiptAllocationService,
                          ReceiptAllocationResponseAssembler allocationResponseAssembler,
                          ReceiptSettlementSyncService settlementSyncService,
                          SourceAllocationLockService sourceAllocationLockService,
                          SupplierPrepaymentBalanceService supplierPrepaymentBalanceService,
                          CompanySettingQuery companySettingService) {
        this.idGenerator = snowflakeIdGenerator;
        this.receiptRepository = receiptRepository;
        this.receiptMapper = receiptMapper;
        this.applyService = applyService;
        this.receiptAllocationService = receiptAllocationService;
        this.allocationResponseAssembler = allocationResponseAssembler;
        this.settlementSyncService = settlementSyncService;
        this.sourceAllocationLockService = sourceAllocationLockService;
        this.supplierPrepaymentBalanceService = supplierPrepaymentBalanceService;
        this.companySettingService = companySettingService;
    }

    @Transactional(readOnly = true)
    public Page<ReceiptResponse> page(PageQuery query, PageFilter filter) {
        Specification<Receipt> spec = Specs.<Receipt>keywordLike(
                        filter.keyword(),
                        "receiptNo",
                        "counterpartyCode",
                        "counterpartyName",
                        "customerName",
                        "projectName"
                )
                .and(Specs.equalIfPresent("customerName", filter.name()))
                .and(Specs.equalIfPresent("counterpartyType", filter.businessType()))
                .and(Specs.equalValueIfPresent("settlementCompanyId", filter.settlementCompanyId()))
                .and(Specs.documentStatus(filter.status()))
                .and(Specs.betweenIfPresent("receiptDate", filter.startDate(), filter.endDate()));
        Page<Receipt> entities = pageEntities(query, spec);
        // 资金账户快照按整页批量解析（一次查询），不能放到逐行的 toResponse 里，否则分页会出现 N+1。
        Map<Long, SettlementAccountSnapshot> accounts = settlementAccountIndex(entities.getContent());
        return entities.map(entity -> enrichAccount(receiptMapper.toResponse(entity), accounts));
    }

    @Transactional(readOnly = true)
    public ReceiptResponse detail(Long id) {
        return toDetailResponse(requireDetailEntity(id));
    }

    @Transactional
    public ReceiptResponse create(ReceiptRequest request) {
        ReceiptResponse created = createReceipt(
                request.audit() ? withStatus(request, StatusConstants.DRAFT) : request);
        if (request.audit()) {
            return updateStatus(created.id(), StatusConstants.AUDITED);
        }
        return created;
    }

    /**
     * 整体替换写路径（{@code PUT /api/v2.0/receipts/{id}}）。
     *
     * <p><b>版本前置条件：</b>{@code expectedVersion} 来自 {@code X-Resource-Version}，与实体 {@code @Version} 比对：不一致抛 412
     * （{@link ErrorCode#PRECONDITION_FAILED}），避免「A 打开表单 → B 保存 → A 保存」静默覆盖。
     * 缺少版本头返回 428 由入口（控制器）负责。</p>
     *
     * <p><b>响应必须带最终版本：</b>收尾统一走 {@link #refreshedDetail}（flush 后重新装配）——
     * {@code @Version} 在 flush 时才自增，返回中途快照会让客户端拿到旧版本，下一次保存必然 412。</p>
     */
    @Transactional
    public ReceiptResponse update(Long id, ReceiptRequest request, Long expectedVersion) {
        // 与 updateStatus / delete 保持统一加锁顺序：先锁收款单根行，再锁来源对账单/期初余额，
        // 消除 PUT(含 audit=true) 与并发 PATCH /status、DELETE 之间的 AB-BA 死锁。
        lockReceiptRoot(id);
        updateReceipt(id, request.audit() ? withStatus(request, StatusConstants.DRAFT) : request,
                expectedVersion);
        if (request.audit()) {
            updateStatus(id, StatusConstants.AUDITED);
        }
        return refreshedDetail(id);
    }

    @Transactional
    public ReceiptResponse updateStatus(Long id, String status) {
        lockReceiptRoot(id);
        return doUpdateStatus(id, status);
    }

    @Transactional
    public void delete(Long id) {
        lockReceiptRoot(id);
        Receipt entity = requireEntity(id);
        STATUS_GUARD.assertDeleteAllowed(entity);
        beforeDelete(entity);
        entity.setDeletedFlag(true);
        saveEntity(entity);
        log.info("{} deleted: id={}", entity.getClass().getSimpleName(), id);
    }

    /**
     * 基类 create 的显式内联：雪花 ID → 归一化 → 校验 → 应用 → 终态双写守卫 → 保存。
     */
    private ReceiptResponse createReceipt(ReceiptRequest request) {
        Receipt entity = newEntity();
        long entityId = idGenerator.nextId();
        assignId(entity, entityId);
        ReceiptRequest normalized = normalizeCreateRequest(request, entityId);
        validateCreate(normalized);
        apply(entity, normalized);
        STATUS_GUARD.assertRequestDidNotWriteFinalStatus(entity);
        ReceiptResponse response = toSavedResponse(saveCreatedEntity(entity, normalized));
        log.info("{} created: id={}", entity.getClass().getSimpleName(), entityId);
        return response;
    }

    /**
     * 基类 update 的显式内联，状态断言序列逐字保持：
     * 版本前置条件 → 编辑状态守卫 → 更新校验 → 快照当前状态 → 应用请求 →
     * assertRequestStatusTransitionAllowed → allowRequestToWriteFinalStatus 分支下的
     * assertRequestDidNotWriteFinalStatus → 保存。
     *
     * <p>版本校验紧跟在「加载实体」之后、任何业务校验之前：前置条件的语义是
     * 「你编辑的这一版是否仍然是最新版」，它先于字段合法性判断才有意义；
     * 实体不存在仍先由 {@link #requireEntity} 返回 404。</p>
     */
    private ReceiptResponse updateReceipt(Long id, ReceiptRequest request, Long expectedVersion) {
        Receipt entity = requireEntity(id);
        ResourceVersionPrecondition.verify(expectedVersion, entity.getVersion(), "收款单");
        ReceiptRequest normalized = normalizeUpdateRequest(entity, request);
        // 基类 allowProtectedStatusUpdate 默认 false：受保护状态单据不允许普通编辑。
        STATUS_GUARD.assertEditAllowed(entity, false);
        validateUpdate(entity, normalized);
        Optional<String> currentStatus = STATUS_GUARD.resolveStatus(entity);
        apply(entity, normalized);
        STATUS_GUARD.assertRequestStatusTransitionAllowed(entity, currentStatus, allowedStatusTransitions());
        // 基类 allowRequestToWriteFinalStatus 默认 false：普通保存一律拒绝终态写入。
        STATUS_GUARD.assertRequestDidNotWriteFinalStatus(entity);
        ReceiptResponse response = toSavedResponse(saveUpdatedEntity(entity, normalized));
        log.info("{} updated: id={}", entity.getClass().getSimpleName(), id);
        return response;
    }

    /**
     * 基类 updateStatus 的显式内联：等值短路 → 迁移表校验 → beforeStatusUpdate → 写状态 → 状态保存。
     */
    private ReceiptResponse doUpdateStatus(Long id, String status) {
        Receipt entity = requireEntity(id);
        String currentStatus = STATUS_GUARD.resolveStatus(entity).orElse("");
        String nextStatus = STATUS_GUARD.normalizeRequiredStatus(status);
        if (currentStatus.equals(nextStatus)) {
            return toSavedResponse(entity);
        }
        StatusTransitionPermissionGuard.requireForTransition(ModuleKeys.RECEIPT, currentStatus, nextStatus);
        STATUS_GUARD.validateStatusTransition(allowedStatusTransitions(), currentStatus, nextStatus);
        beforeStatusUpdate(entity, currentStatus, nextStatus);
        STATUS_GUARD.writeStatus(entity, nextStatus);
        ReceiptResponse response = toSavedResponse(saveEntity(entity));
        log.info(
                "{} status updated: id={}, {} -> {}",
                entity.getClass().getSimpleName(),
                id,
                currentStatus,
                nextStatus
        );
        return response;
    }

    protected void validateCreate(ReceiptRequest request) {
        ensureReceiptNoUnique(request.receiptNo());
    }

    protected void validateUpdate(Receipt entity, ReceiptRequest request) {
        if (StatusConstants.AUDITED.equals(entity.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "已审核收款单禁止修改");
        }
        if (!entity.getReceiptNo().equals(request.receiptNo())) {
            ensureReceiptNoUnique(request.receiptNo());
        }
    }

    protected ReceiptRequest normalizeCreateRequest(ReceiptRequest request, long entityId) {
        return new ReceiptRequest(
                resolveCreateBusinessNo(entityId),
                request.counterpartyType(),
                request.counterpartyId(),
                request.counterpartyCode(),
                request.counterpartyName(),
                request.receiptPurpose(),
                request.customerId(),
                request.customerCode(),
                request.customerName(),
                request.projectId(),
                request.projectName(),
                request.settlementCompanyId(),
                request.settlementCompanyName(),
                request.accountId(),
                request.sourceCustomerStatementId(),
                request.receiptDate(),
                request.payType(),
                request.amount(),
                request.status(),
                request.operatorName(),
                request.remark(),
                request.items(),
                request.audit()
        );
    }

    private ReceiptRequest withStatus(ReceiptRequest request, String status) {
        return new ReceiptRequest(
                request.receiptNo(),
                request.counterpartyType(),
                request.counterpartyId(),
                request.counterpartyCode(),
                request.counterpartyName(),
                request.receiptPurpose(),
                request.customerId(),
                request.customerCode(),
                request.customerName(),
                request.projectId(),
                request.projectName(),
                request.settlementCompanyId(),
                request.settlementCompanyName(),
                request.accountId(),
                request.sourceCustomerStatementId(),
                request.receiptDate(),
                request.payType(),
                request.amount(),
                status,
                request.operatorName(),
                request.remark(),
                request.items(),
                request.audit()
        );
    }

    protected ReceiptRequest normalizeUpdateRequest(Receipt entity, ReceiptRequest request) {
        return new ReceiptRequest(
                entity.getReceiptNo(),
                request.counterpartyType(),
                request.counterpartyId(),
                request.counterpartyCode(),
                request.counterpartyName(),
                request.receiptPurpose(),
                request.customerId(),
                request.customerCode(),
                request.customerName(),
                request.projectId(),
                request.projectName(),
                request.settlementCompanyId(),
                request.settlementCompanyName(),
                request.accountId(),
                request.sourceCustomerStatementId(),
                request.receiptDate(),
                request.payType(),
                request.amount(),
                request.status(),
                request.operatorName(),
                request.remark(),
                request.items(),
                request.audit()
        );
    }

    protected Receipt newEntity() {
        return new Receipt();
    }

    protected void assignId(Receipt entity, Long id) {
        entity.setId(id);
    }

    protected Optional<Receipt> findActiveEntity(Long id) {
        return receiptRepository.findByIdAndDeletedFlagFalse(id);
    }

    protected Optional<Receipt> findVisibleEntity(Long id) {
        return receiptRepository.findById(id);
    }

    protected String notFoundMessage() {
        return "收款单不存在";
    }

    protected boolean allowViewingDeletedRecords() {
        return true;
    }

    protected Set<StatusTransition> allowedStatusTransitions() {
        return StatusConstants.DRAFT_TO_AUDITED_TRANSITIONS;
    }

    protected void beforeStatusUpdate(Receipt entity, String currentStatus, String nextStatus) {
        if (StatusConstants.AUDITED.equals(currentStatus)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "已审核收款单禁止反审核");
        }
        if (ReceiptPurposes.isSupplierReceipt(entity.getReceiptPurpose())) {
            if (entity.getCounterpartyId() == null || entity.getSettlementCompanyId() == null) {
                throw new BusinessException(ErrorCode.BUSINESS_ERROR, "供应商收款缺少供应商或结算主体身份");
            }
            supplierPrepaymentBalanceService.validateSupplierReceipt(entity, nextStatus);
            return;
        }
        lockAllocationStatements(entity, null);
        settlementSyncService.captureOriginalAllocationStatementIds(entity);
        receiptAllocationService.validateExistingAllocationsForSettlement(entity, nextStatus);
    }

    protected void beforeDelete(Receipt entity) {
        if (StatusConstants.AUDITED.equals(entity.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "已审核收款单禁止删除");
        }
        if (StatusConstants.LEGACY_RECEIVED.equals(entity.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "历史已收款单据仅供查询，不允许删除");
        }
        lockAllocationStatements(entity, null);
    }

    protected ReceiptResponse toDetailResponse(Receipt entity) {
        ReceiptResponse response = receiptMapper.toResponse(entity);
        SettlementAccountSnapshot account = companySettingService.settlementAccountSnapshot(
                entity.getSettlementCompanyId(), entity.getAccountId());
        return new ReceiptResponse(
                response.id(),
                response.receiptNo(),
                response.counterpartyType(),
                response.counterpartyId(),
                response.counterpartyCode(),
                response.counterpartyName(),
                response.receiptPurpose(),
                response.customerId(),
                response.customerCode(),
                response.customerName(),
                response.projectId(),
                response.projectName(),
                response.settlementCompanyId(),
                response.settlementCompanyName(),
                response.accountId(),
                account == null ? null : account.accountName(),
                account == null ? null : account.accountNo(),
                response.sourceCustomerStatementId(),
                response.receiptDate(),
                response.payType(),
                response.amount(),
                response.status(),
                response.deletedFlag(),
                response.operatorName(),
                response.remark(),
                allocationResponseAssembler.toResponses(entity),
                // 版本是写接口的前置条件来源: 列表/详情/更新响应都必须带上，
                // 否则客户端无从表达「我编辑的是哪一版」。
                response.version()
        );
    }

    protected ReceiptResponse toSavedResponse(Receipt entity) {
        return toDetailResponse(entity);
    }

    protected void apply(Receipt entity, ReceiptRequest request) {
        lockAllocationStatements(entity, request);
        applyService.apply(entity, request, this::nextId);
    }

    protected Receipt saveEntity(Receipt entity) {
        Receipt saved = receiptRepository.save(entity);
        settlementSyncService.syncCustomerStatements(saved);
        return saved;
    }

    protected Receipt saveCreatedEntity(Receipt entity, ReceiptRequest request) {
        return saveEntity(entity);
    }

    protected Receipt saveUpdatedEntity(Receipt entity, ReceiptRequest request) {
        return saveEntity(entity);
    }

    /**
     * 写路径收尾：先 flush 把 {@code @Version} 推进到本事务的最终值，再重新装配详情。
     *
     * <p><b>为什么必须 flush：</b>{@code @Version} 在 flush 时才自增。整体替换写路径里
     * 「保存单据 → 同步客户对账单 → 状态迁移（audit 分支）」会连续写同一实体，
     * 直接返回中途装配的响应会让客户端拿到**旧版本号**，下一次保存必然 412。
     * 重新装配而不是只改版本号，是为了让响应里其它字段与被推进的版本自洽。</p>
     */
    private ReceiptResponse refreshedDetail(Long id) {
        receiptRepository.flush();
        return toDetailResponse(requireEntity(id));
    }

    protected ReceiptResponse toResponse(Receipt entity) {
        return enrichAccount(receiptMapper.toResponse(entity), settlementAccountIndex(List.of(entity)));
    }

    /** 按整批单据的结算主体一次性解析资金账户快照，返回 accountId -> 快照。 */
    private Map<Long, SettlementAccountSnapshot> settlementAccountIndex(List<Receipt> receipts) {
        return companySettingService.settlementAccountSnapshots(receipts.stream()
                .map(Receipt::getSettlementCompanyId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet()));
    }

    private ReceiptResponse enrichAccount(ReceiptResponse response,
                                          Map<Long, SettlementAccountSnapshot> accounts) {
        SettlementAccountSnapshot account = response.accountId() == null ? null : accounts.get(response.accountId());
        return account == null ? response : response.withAccount(account.accountName(), account.accountNo());
    }

    private void lockAllocationStatements(Receipt entity, ReceiptRequest request) {
        TreeSet<Long> openingBalanceIds = new TreeSet<>();
        TreeSet<Long> customerStatementIds = new TreeSet<>();
        if (entity != null && !ReceiptPurposes.isSupplierReceipt(entity.getReceiptPurpose())) {
            openingBalanceIds.addAll(existingAllocationOpeningBalanceIds(entity));
            customerStatementIds.addAll(existingAllocationStatementIds(entity));
        }
        if (request != null && !ReceiptPurposes.isSupplierReceipt(request.receiptPurpose())) {
            openingBalanceIds.addAll(requestedAllocationOpeningBalanceIds(request));
            customerStatementIds.addAll(requestedAllocationStatementIds(request));
        }
        if (openingBalanceIds.isEmpty()) {
            sourceAllocationLockService.lockStatementSources(
                    List.copyOf(customerStatementIds),
                    List.of()
            );
            return;
        }
        sourceAllocationLockService.lockReceiptAllocationSources(
                List.copyOf(openingBalanceIds),
                List.copyOf(customerStatementIds)
        );
    }

    private List<Long> existingAllocationOpeningBalanceIds(Receipt entity) {
        if (entity.getItems() == null || entity.getItems().isEmpty()) {
            return List.of();
        }
        return entity.getItems().stream()
                .map(ReceiptAllocation::getSourceOpeningBalanceId)
                .filter(Objects::nonNull)
                .toList();
    }

    private List<Long> requestedAllocationOpeningBalanceIds(ReceiptRequest request) {
        if (request.items() == null || request.items().isEmpty()) {
            return List.of();
        }
        return request.items().stream()
                .map(ReceiptAllocationRequest::sourceOpeningBalanceId)
                .filter(Objects::nonNull)
                .toList();
    }

    private List<Long> existingAllocationStatementIds(Receipt entity) {
        if (entity.getItems() != null && !entity.getItems().isEmpty()) {
            return entity.getItems().stream()
                    .map(ReceiptAllocation::getSourceCustomerStatementId)
                    .filter(java.util.Objects::nonNull)
                    .toList();
        }
        return entity.getSourceCustomerStatementId() == null
                ? List.of()
                : List.of(entity.getSourceCustomerStatementId());
    }

    private List<Long> requestedAllocationStatementIds(ReceiptRequest request) {
        if (request.items() != null && !request.items().isEmpty()) {
            return request.items().stream()
                    .map(ReceiptAllocationRequest::sourceCustomerStatementId)
                    .filter(java.util.Objects::nonNull)
                    .toList();
        }
        return request.sourceCustomerStatementId() == null
                ? List.of()
                : List.of(request.sourceCustomerStatementId());
    }

    private Receipt requireEntity(Long id) {
        return findActiveEntity(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, notFoundMessage()));
    }

    private Receipt requireDetailEntity(Long id) {
        if (allowViewingDeletedRecords()) {
            return findVisibleEntity(id)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, notFoundMessage()));
        }
        return requireEntity(id);
    }

    private Page<Receipt> pageEntities(PageQuery query, Specification<Receipt> specification) {
        Specification<Receipt> effectiveSpec =
                VISIBILITY_POLICY.applyDeletedVisibility(specification, allowViewingDeletedRecords());
        return receiptRepository.findAll(effectiveSpec, query.toPageable("id"));
    }

    private long nextId() {
        return idGenerator.nextId();
    }

    private String resolveCreateBusinessNo(Long entityId) {
        if (entityId == null || entityId <= 0) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, ValidationMessages.SNOWFLAKE_ID_NOT_ASSIGNED);
        }
        return String.valueOf(entityId);
    }

    private void ensureReceiptNoUnique(String receiptNo) {
        if (receiptRepository.existsByReceiptNoAndDeletedFlagFalse(receiptNo)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "收款单号已存在");
        }
    }

    private void lockReceiptRoot(Long id) {
        receiptRepository.findByIdAndDeletedFlagFalseForUpdate(id);
    }
}
