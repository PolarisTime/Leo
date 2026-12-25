package com.leo.erp.logistics.bill.service;

import com.leo.erp.security.permission.StatusTransitionPermissionGuard;
import com.leo.erp.common.support.ValidationMessages;
import com.leo.erp.common.support.ModuleCatalog;
import com.leo.erp.common.support.ModuleKeys;
import com.leo.erp.common.charge.api.DocumentChargeItemResponse;
import com.leo.erp.common.charge.service.DocumentChargeItemService;
import com.leo.erp.common.api.PageFilter;
import com.leo.erp.common.api.PageQuery;
import com.leo.erp.common.concurrency.SourceAllocationLockService;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.persistence.Specs;
import com.leo.erp.common.service.CrudStatusGuard;
import com.leo.erp.common.service.CrudVisibilityPolicy;
import com.leo.erp.common.support.BusinessDocumentValidator;
import com.leo.erp.common.support.BusinessStatusValidator;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.common.support.StatusTransition;
import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.logistics.bill.domain.entity.FreightBill;
import com.leo.erp.logistics.bill.domain.entity.FreightBillItem;
import com.leo.erp.logistics.bill.domain.enums.FreightSettlementMode;
import com.leo.erp.logistics.bill.mapper.FreightBillMapper;
import com.leo.erp.logistics.bill.repository.FreightBillItemRepository;
import com.leo.erp.logistics.bill.repository.FreightBillRepository;
import com.leo.erp.logistics.bill.web.dto.FreightBillItemResponse;
import com.leo.erp.logistics.bill.web.dto.FreightBillRequest;
import com.leo.erp.logistics.bill.web.dto.FreightBillResponse;
import com.leo.erp.master.api.CarrierQuery;
import com.leo.erp.master.api.VehicleQuery;
import com.leo.erp.system.company.api.CompanySettingQuery;
import com.leo.erp.system.operationlog.event.BusinessOperationEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Service
public class FreightBillService {

    private static final Logger log = LoggerFactory.getLogger(FreightBillService.class);
    private static final String[] SEARCH_FIELDS = {"billNo", "carrierCode", "carrierName"};
    private static final String MODULE_KEY = ModuleKeys.FREIGHT_BILL;
    private static final CrudStatusGuard<FreightBill> STATUS_GUARD = CrudStatusGuard.forStatusAwareEntities();
    private static final CrudVisibilityPolicy VISIBILITY_POLICY = new CrudVisibilityPolicy();

    private final SnowflakeIdGenerator idGenerator;
    private final FreightBillRepository repository;
    private final FreightBillMapper mapper;
    private final FreightBillApplyService applyService;
    private final FreightBillCarrierResolver carrierResolver;
    private final CompanySettingQuery companySettingService;
    private final SourceAllocationLockService sourceAllocationLockService;
    private final FreightBillDownstreamMutationGuard downstreamMutationGuard;
    private final VehicleQuery vehicleQuery;
    private final BusinessOperationEventPublisher businessOperationEventPublisher;
    private final DocumentChargeItemService documentChargeItemService;
    private final FreightBillItemRepository freightBillItemRepository;

    public FreightBillService(FreightBillRepository repository,
                              SnowflakeIdGenerator idGenerator,
                              FreightBillMapper mapper,
                              FreightBillApplyService applyService,
                              CarrierQuery carrierQuery,
                              CompanySettingQuery companySettingService,
                              SourceAllocationLockService sourceAllocationLockService,
                              FreightBillDownstreamMutationGuard downstreamMutationGuard,
                              VehicleQuery vehicleQuery,
                              BusinessOperationEventPublisher businessOperationEventPublisher,
                              DocumentChargeItemService documentChargeItemService,
                              FreightBillItemRepository freightBillItemRepository) {
        this.idGenerator = idGenerator;
        this.repository = repository;
        this.mapper = mapper;
        this.applyService = applyService;
        this.carrierResolver = new FreightBillCarrierResolver(carrierQuery);
        this.companySettingService = companySettingService;
        this.sourceAllocationLockService = sourceAllocationLockService;
        this.downstreamMutationGuard = downstreamMutationGuard;
        this.vehicleQuery = vehicleQuery;
        this.businessOperationEventPublisher = businessOperationEventPublisher;
        this.documentChargeItemService = documentChargeItemService;
        this.freightBillItemRepository = freightBillItemRepository;
    }

    @Transactional(readOnly = true)
    public Page<FreightBillResponse> page(PageQuery query, PageFilter filter) {
        return page(query, filter, null, null);
    }

    @Transactional(readOnly = true)
    public Page<FreightBillResponse> page(PageQuery query, PageFilter filter, String carrierCode) {
        return page(query, filter, carrierCode, null);
    }

    /**
     * 物流单列表查询 —— <b>唯一出口</b>。
     *
     * <p>上面两个重载只为兼容既有调用方而保留（签名不变），最终都收敛到这里；
     * 新增筛选条件只改这一处，不要在下沉的重载里各写一份 Specification。</p>
     *
     * @param productKeyword 「商品信息」筛选（品牌/材质/规格/长度），按<b>明细行</b>匹配而非单据头。
     *        字段清单取 {@code Specs.PRODUCT_SEARCH_FIELDS}（唯一来源，已含 length），
     *        与采购订单/采购入库/销售订单/销售出库/销售退货同一口径，本类不再声明一份。
     *        单据头关键字（单号/承运商编码/承运商名称）仍走 {@code filter.keyword()} + SEARCH_FIELDS，
     *        两条条件相互独立：把商品字段混进 SEARCH_FIELDS 会改变单据头筛选语义。
     */
    @Transactional(readOnly = true)
    public Page<FreightBillResponse> page(PageQuery query, PageFilter filter, String carrierCode,
                                          String productKeyword) {
        Specification<FreightBill> spec = Specs.<FreightBill>keywordLike(filter.keyword(), SEARCH_FIELDS)
                // 「商品信息」按明细集合匹配: "items" 即 FreightBill.items(FreightBillItem, @OneToMany, 已 LSP 核实)
                .and(Specs.collectionKeywordLike(productKeyword, "items", Specs.PRODUCT_SEARCH_FIELDS))
                .and(Specs.equalValueIfPresent("carrierId", filter.carrierId()))
                .and(Specs.equalIfPresent("carrierCode", carrierCode))
                .and(Specs.equalIfPresent("carrierName", filter.name()))
                .and(Specs.equalValueIfPresent("settlementCompanyId", filter.settlementCompanyId()))
                .and(Specs.documentStatus(filter.status()))
                .and(Specs.betweenIfPresent("billTime", filter.startDate(), filter.endDate()));
        return pageEntities(query, spec).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public FreightBillResponse detail(Long id) {
        return toDetailResponse(requireDetailEntity(id));
    }

    @Transactional
    public FreightBillResponse create(FreightBillRequest request) {
        FreightBillResponse created = createBill(
                request.audit() ? copyRequestWithStatus(request, StatusConstants.DRAFT) : request);
        documentChargeItemService.sync(MODULE_KEY, created.id(), request.chargeItems());
        if (request.audit()) {
            updateStatus(created.id(), StatusConstants.AUDITED);
        }
        return refreshedDetail(created.id());
    }

    @Transactional
    public FreightBillResponse update(Long id, FreightBillRequest request) {
        updateBill(id,
                request.audit() ? copyRequestWithStatus(request, StatusConstants.DRAFT) : request);
        documentChargeItemService.sync(MODULE_KEY, id, request.chargeItems());
        if (request.audit()) {
            updateStatus(id, StatusConstants.AUDITED);
        }
        return refreshedDetail(id);
    }

    @Transactional
    public FreightBillResponse updateStatus(Long id, String status) {
        FreightBill bill = requireEntity(id);
        String currentStatus = bill.getStatus();
        FreightBillResponse response = doUpdateStatus(id, status);
        if (!Objects.equals(currentStatus, response.status())) {
            String actionType = StatusConstants.DRAFT.equals(response.status()) ? "反审核" : "审核";
            publishEvent(bill, "FREIGHT_BILL_STATUS_CHANGED", actionType,
                    "物流单状态 " + currentStatus + " -> " + response.status());
        }
        return response;
    }

    @Transactional
    public void delete(Long id) {
        FreightBill entity = requireEntity(id);
        STATUS_GUARD.assertDeleteAllowed(entity);
        beforeDelete(entity);
        entity.setDeletedFlag(true);
        saveEntity(entity);
        afterDelete(entity);
        log.info("{} deleted: id={}", entity.getClass().getSimpleName(), id);
    }

    /**
     * 基类 create 的显式内联：雪花 ID → 归一化 → 校验 → 应用 → 终态双写守卫 → 保存。
     */
    private FreightBillResponse createBill(FreightBillRequest request) {
        FreightBill entity = newEntity();
        long entityId = idGenerator.nextId();
        assignId(entity, entityId);
        FreightBillRequest normalized = normalizeCreateRequest(request, entityId);
        validateCreate(normalized);
        apply(entity, normalized);
        STATUS_GUARD.assertRequestDidNotWriteFinalStatus(entity);
        FreightBillResponse response = toSavedResponse(saveCreatedEntity(entity, normalized));
        log.info("{} created: id={}", entity.getClass().getSimpleName(), entityId);
        return response;
    }

    /**
     * 基类 update 的显式内联，状态断言序列逐字保持：
     * 编辑状态守卫 → 更新校验 → 快照当前状态 → 应用请求 →
     * assertRequestStatusTransitionAllowed → allowRequestToWriteFinalStatus 分支下的
     * assertRequestDidNotWriteFinalStatus → 保存。
     */
    private FreightBillResponse updateBill(Long id, FreightBillRequest request) {
        FreightBill entity = requireEntity(id);
        FreightBillRequest normalized = normalizeUpdateRequest(entity, request);
        STATUS_GUARD.assertEditAllowed(entity, allowProtectedStatusUpdate(entity, normalized));
        validateUpdate(entity, normalized);
        Optional<String> currentStatus = STATUS_GUARD.resolveStatus(entity);
        apply(entity, normalized);
        STATUS_GUARD.assertRequestStatusTransitionAllowed(entity, currentStatus, allowedStatusTransitions());
        // 基类 allowRequestToWriteFinalStatus 默认 false：普通保存一律拒绝终态写入。
        STATUS_GUARD.assertRequestDidNotWriteFinalStatus(entity);
        FreightBillResponse response = toSavedResponse(saveUpdatedEntity(entity, normalized));
        log.info("{} updated: id={}", entity.getClass().getSimpleName(), id);
        return response;
    }

    /**
     * 基类 updateStatus 的显式内联：等值短路 → 迁移表校验 → beforeStatusUpdate → 写状态 → 状态保存。
     */
    private FreightBillResponse doUpdateStatus(Long id, String status) {
        FreightBill entity = requireEntity(id);
        String currentStatus = STATUS_GUARD.resolveStatus(entity).orElse("");
        String nextStatus = STATUS_GUARD.normalizeRequiredStatus(status);
        if (currentStatus.equals(nextStatus)) {
            return toSavedResponse(entity);
        }
        StatusTransitionPermissionGuard.requireForTransition(MODULE_KEY, currentStatus, nextStatus);
        STATUS_GUARD.validateStatusTransition(allowedStatusTransitions(), currentStatus, nextStatus);
        beforeStatusUpdate(entity, currentStatus, nextStatus);
        STATUS_GUARD.writeStatus(entity, nextStatus);
        FreightBillResponse response = toSavedResponse(saveEntity(entity));
        log.info(
                "{} status updated: id={}, {} -> {}",
                entity.getClass().getSimpleName(),
                id,
                currentStatus,
                nextStatus
        );
        return response;
    }

    protected FreightBillResponse toDetailResponse(FreightBill entity) {
        FreightBillResponse response = mapper.toResponse(entity);
        List<DocumentChargeItemResponse> chargeItems =
                documentChargeItemService.list(MODULE_KEY, entity.getId());
        BigDecimal totalExpenseAmount = documentChargeItemService.sumAmount(chargeItems);
        return new FreightBillResponse(
                response.id(), response.billNo(), response.carrierId(), response.carrierCode(), response.carrierName(),
                response.settlementCompanyId(), response.settlementCompanyName(), response.vehicleId(),
                response.vehiclePlate(), response.billTime(),
                response.unitPrice(), response.totalWeight(), response.totalFreight(),
                response.settlementMode(), response.fixedFreightAmount(), response.tonnageFreightAmount(),
                response.status(), response.deletedFlag(), response.remark(),
                entity.getItems().stream().map(this::toItemResponse).toList(),
                totalExpenseAmount, chargeItems
        );
    }

    private FreightBillItemResponse toItemResponse(FreightBillItem item) {
        return new FreightBillItemResponse(
                item.getId(), item.getLineNo(), item.getSourceNo(), item.getSettlementCompanyId(),
                item.getSettlementCompanyName(), item.getCustomerId(), item.getCustomerName(), item.getProjectId(),
                item.getProjectName(), item.getMaterialId(), item.getMaterialCode(), resolveMaterialName(item),
                item.getBrand(), item.getCategory(), item.getMaterial(), item.getSpec(), item.getLength(),
                item.getQuantity(), item.getQuantityUnit(), item.getPieceWeightTon(), item.getPiecesPerBundle(),
                item.getBatchNo(), item.getBatchNoNormalized(), item.getWeightTon(), item.getWarehouseId(),
                item.getWarehouseName(), null, null, item.getSourceSalesOrderItemId()
        );
    }

    protected void validateCreate(FreightBillRequest request) {
        if (repository.existsByBillNoAndDeletedFlagFalse(request.billNo())) {
            throw business("物流单号已存在");
        }
        String status = BusinessDocumentValidator.trimToNull(request.status());
        if (status != null && !StatusConstants.DRAFT.equals(status)) {
            throw business("新物流单只能保存为草稿");
        }
    }

    protected void validateUpdate(FreightBill entity, FreightBillRequest request) {
        if (!entity.getBillNo().equals(request.billNo())
                && repository.existsByBillNoAndDeletedFlagFalse(request.billNo())) {
            throw business("物流单号已存在");
        }
    }

    protected FreightBillRequest normalizeCreateRequest(FreightBillRequest request, long entityId) {
        return copyRequest(request, resolveCreateBusinessNo(entityId));
    }

    protected FreightBillRequest normalizeUpdateRequest(FreightBill entity, FreightBillRequest request) {
        assertOrdinaryUpdateKeepsStatus(entity.getStatus(), request.status());
        return copyRequest(request, entity.getBillNo());
    }

    private FreightBillRequest copyRequest(FreightBillRequest request, String billNo) {
        return new FreightBillRequest(
                billNo, request.carrierId(), request.carrierCode(), request.carrierName(),
                request.settlementCompanyId(), request.settlementCompanyName(), request.vehicleId(),
                request.vehiclePlate(), request.billTime(),
                request.unitPrice(), request.settlementMode(), request.fixedFreightAmount(),
                request.status(), request.remark(), request.items(), request.chargeItems(), request.audit()
        );
    }

    private FreightBillRequest copyRequestWithStatus(FreightBillRequest request, String status) {
        return new FreightBillRequest(
                request.billNo(), request.carrierId(), request.carrierCode(), request.carrierName(),
                request.settlementCompanyId(), request.settlementCompanyName(), request.vehicleId(),
                request.vehiclePlate(), request.billTime(),
                request.unitPrice(), request.settlementMode(), request.fixedFreightAmount(),
                status, request.remark(), request.items(), request.chargeItems(), request.audit()
        );
    }

    private void assertOrdinaryUpdateKeepsStatus(String currentStatus, String requestedStatus) {
        String normalized = BusinessDocumentValidator.trimToNull(requestedStatus);
        if (normalized != null && !Objects.equals(currentStatus, normalized)) {
            throw business("物流单状态只能通过审核或反审核操作变更");
        }
    }

    protected Set<StatusTransition> allowedStatusTransitions() {
        return StatusConstants.FREIGHT_BILL_AUDIT_TRANSITIONS;
    }

    private boolean allowProtectedStatusUpdate(FreightBill entity, FreightBillRequest request) {
        // 基类 allowProtectedStatusUpdate 默认 false：受保护状态单据不允许普通编辑。
        return false;
    }

    protected void apply(FreightBill entity, FreightBillRequest request) {
        String nextStatus = BusinessStatusValidator.normalizeWithDefault(
                request.status(), StatusConstants.DRAFT, "物流单状态", StatusConstants.ALLOWED_FREIGHT_BILL_STATUS
        );
        FreightBillCarrierResolver.CarrierSnapshot carrier = carrierResolver.resolve(
                request.carrierId(), request.carrierCode(), request.carrierName()
        );
        if (entity.getCarrierId() != null && !Objects.equals(entity.getCarrierId(), carrier.id())) {
            throw business("物流单保存后不能更换物流商");
        }
        VehicleSnapshot vehicle = resolveVehicle(request, carrier);
        // 结算口径必须先校验并落到实体, applyItems 依据实体上的口径算「本次结算金额」。
        applySettlementTerms(entity, request);
        entity.setBillNo(request.billNo());
        entity.setCarrierId(carrier.id());
        entity.setCarrierCode(carrier.code());
        entity.setCarrierName(carrier.name());
        applySettlementCompany(entity, request, carrier);
        entity.setVehicleId(vehicle.id());
        entity.setVehiclePlate(vehicle.plate());
        entity.setBillTime(request.billTime());
        entity.setUnitPrice(request.unitPrice());
        entity.setStatus(nextStatus);
        entity.setRemark(request.remark());
        applyService.applyItems(entity, request, this::nextId);
    }

    /**
     * 解析并落定本次结算口径(结算方式 + 固定运费金额), 非法组合抛 422(BUSINESS_ERROR, 消息可直接展示)。
     *
     * <p><b>「未携带」与「显式值」语义不同</b>(与报价单关联口径同一原则, 漏字段不得被当成要清空):</p>
     * <ul>
     *   <li>{@code settlementMode} 为 null: <b>保持原值</b>(新建时按 BY_TONNAGE) —— 老客户端不带该字段
     *       编辑时不会把「固定运费」静默改回按吨位结算;</li>
     *   <li>{@code fixedFreightAmount} 为 null: 保持原值(新建时为 null); FIXED 生效后金额仍为空则 422;</li>
     *   <li>互斥: BY_TONNAGE 生效时<b>显式</b>给出固定运费金额 → 422(两种模式不能同时给结算额);
     *       BY_TONNAGE 生效且请求未给金额时会把库里遗留的固定金额清空, 避免残留无意义数值;</li>
     *   <li>FIXED 生效时金额必须非 null 且大于 0, 否则 422(0 与负数同样拒绝)。</li>
     * </ul>
     */
    private void applySettlementTerms(FreightBill entity, FreightBillRequest request) {
        FreightSettlementMode mode = request.settlementMode() != null
                ? request.settlementMode()
                : Optional.ofNullable(entity.getSettlementMode()).orElse(FreightSettlementMode.BY_TONNAGE);
        if (mode == FreightSettlementMode.BY_TONNAGE) {
            if (request.fixedFreightAmount() != null) {
                throw business("按吨位结算时不需要填写固定运费金额");
            }
            entity.setSettlementMode(FreightSettlementMode.BY_TONNAGE);
            entity.setFixedFreightAmount(null);
            return;
        }
        BigDecimal fixedAmount = request.fixedFreightAmount() != null
                ? request.fixedFreightAmount()
                : entity.getFixedFreightAmount();
        if (fixedAmount == null || fixedAmount.signum() <= 0) {
            throw business("固定运费结算必须填写大于0的固定运费金额");
        }
        entity.setSettlementMode(FreightSettlementMode.FIXED);
        entity.setFixedFreightAmount(TradeItemCalculator.scaleAmount(fixedAmount));
    }

    protected void beforeStatusUpdate(FreightBill entity, String currentStatus, String nextStatus) {
        lockCurrent(entity);
        if (StatusConstants.AUDITED.equals(currentStatus) && StatusConstants.DRAFT.equals(nextStatus)) {
            downstreamMutationGuard.assertReverseAuditAllowed(entity);
        }
    }

    protected void beforeDelete(FreightBill entity) {
        lockCurrent(entity);
        downstreamMutationGuard.assertDeleteAllowed(entity);
    }

    protected void afterDelete(FreightBill entity) {
        documentChargeItemService.removeAll(MODULE_KEY, entity.getId());
        // 软删除后解绑本单明细的来源销售订单明细引用(与 V203/V204 同口径): 已删除的物流单
        // 不应再通过外键阻止销售订单改单。只写本模块的表。
        int detached = freightBillItemRepository.detachSourceReferencesOfDeletedBill(entity.getId());
        log.debug("detached source references of deleted freight bill: id={}, rows={}", entity.getId(), detached);
        entity.getSourceOrders().forEach(source -> source.setActiveFlag(false));
        publishEvent(entity, "FREIGHT_BILL_DELETED", "删除", "删除物流单 " + entity.getBillNo());
    }

    private void lockCurrent(FreightBill entity) {
        if (entity.getId() != null) {
            sourceAllocationLockService.lockDocumentSources(List.of(), List.of(), List.of(), List.of(entity.getId()));
        }
    }

    private VehicleSnapshot resolveVehicle(FreightBillRequest request,
                                           FreightBillCarrierResolver.CarrierSnapshot carrier) {
        Long requestedId = request.vehicleId();
        String requestedPlate = BusinessDocumentValidator.trimToNull(request.vehiclePlate());
        if (requestedId == null && requestedPlate == null) {
            return VehicleSnapshot.EMPTY;
        }
        VehicleQuery.VehicleSnapshot vehicle;
        if (requestedId != null) {
            vehicle = vehicleQuery.findById(requestedId).orElseThrow(() -> business("车辆不存在"));
        } else {
            List<VehicleQuery.VehicleSnapshot> candidates = vehicleQuery
                    .findByCarrierIdOrderBySortOrder(carrier.id()).stream()
                    .filter(candidate -> Objects.equals(requestedPlate,
                            BusinessDocumentValidator.trimToNull(candidate.plate())))
                    .toList();
            if (candidates.isEmpty()) {
                return new VehicleSnapshot(null, VehiclePlateValidator.normalizeAndValidate(requestedPlate));
            }
            if (candidates.size() != 1) {
                throw business("车牌号对应多辆车，请选择车辆ID");
            }
            vehicle = candidates.get(0);
            log.warn("identity_fallback module=freight-bill field=vehicleId reason=vehicle-plate resolvedId={}",
                    vehicle.id());
        }
        Long vehicleCarrierId = vehicle.carrierId();
        if (carrier.id() != null && !Objects.equals(carrier.id(), vehicleCarrierId)) {
            throw business("车辆不属于所选物流商");
        }
        String plate = BusinessDocumentValidator.trimToNull(vehicle.plate());
        if (requestedPlate != null && !Objects.equals(requestedPlate, plate)) {
            throw business("车辆ID与车牌号不一致");
        }
        return new VehicleSnapshot(vehicle.id(), plate);
    }

    private void applySettlementCompany(FreightBill entity,
                                        FreightBillRequest request,
                                        FreightBillCarrierResolver.CarrierSnapshot carrier) {
        if (carrier.defaultSettlementCompanyId() == null) {
            throw business("物流商未配置默认结算主体，请先完善物流商档案");
        }
        var company = companySettingService.requireActiveSettlementCompanySnapshot(
                carrier.defaultSettlementCompanyId());
        entity.setSettlementCompanyId(company.id());
        entity.setSettlementCompanyName(company.name());
    }

    private String resolveMaterialName(FreightBillItem item) {
        String name = BusinessDocumentValidator.trimToNull(item.getMaterialName());
        return name != null ? name : BusinessDocumentValidator.trimToNull(item.getBrand());
    }

    protected FreightBill newEntity() {
        return new FreightBill();
    }

    protected void assignId(FreightBill entity, Long id) {
        entity.setId(id);
    }

    protected Optional<FreightBill> findActiveEntity(Long id) {
        return repository.findByIdAndDeletedFlagFalse(id);
    }

    protected Optional<FreightBill> findVisibleEntity(Long id) {
        return repository.findById(id);
    }

    protected String notFoundMessage() {
        return "物流单不存在";
    }

    protected boolean allowViewingDeletedRecords() {
        return true;
    }

    protected FreightBill saveEntity(FreightBill entity) {
        return repository.save(entity);
    }

    protected FreightBill saveCreatedEntity(FreightBill entity, FreightBillRequest request) {
        FreightBill saved = saveEntity(entity);
        publishEvent(saved, "FREIGHT_BILL_CREATED", "新增", "新增物流单 " + saved.getBillNo());
        return saved;
    }

    protected FreightBill saveUpdatedEntity(FreightBill entity, FreightBillRequest request) {
        lockCurrent(entity);
        FreightBill saved = saveEntity(entity);
        publishEvent(saved, "FREIGHT_BILL_UPDATED", "编辑", "编辑物流单 " + saved.getBillNo());
        return saved;
    }

    private void publishEvent(FreightBill bill, String eventType, String actionType, String remark) {
        businessOperationEventPublisher.publish(
                eventType,
                ModuleKeys.FREIGHT_BILL,
                ModuleCatalog.moduleName(ModuleKeys.FREIGHT_BILL),
                actionType,
                "FreightBill",
                bill.getId(),
                bill.getBillNo(),
                remark
        );
    }

    protected FreightBillResponse toResponse(FreightBill entity) {
        return mapper.toResponse(entity);
    }

    protected FreightBillResponse toSavedResponse(FreightBill entity) {
        return toDetailResponse(entity);
    }

    /**
     * 写路径收尾：在附加费用同步与审核分支之后 flush 并重新装配详情，
     * 保证响应中的 chargeItems、totalExpenseAmount 与实体持久态一致。
     */
    private FreightBillResponse refreshedDetail(Long id) {
        repository.flush();
        return toDetailResponse(requireEntity(id));
    }

    private FreightBill requireEntity(Long id) {
        return findActiveEntity(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, notFoundMessage()));
    }

    private FreightBill requireDetailEntity(Long id) {
        if (allowViewingDeletedRecords()) {
            return findVisibleEntity(id)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, notFoundMessage()));
        }
        return requireEntity(id);
    }

    private Page<FreightBill> pageEntities(PageQuery query, Specification<FreightBill> specification) {
        Specification<FreightBill> effectiveSpec =
                VISIBILITY_POLICY.applyDeletedVisibility(specification, allowViewingDeletedRecords());
        return repository.findAll(effectiveSpec, query.toPageable("id"));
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

    private BusinessException business(String message) {
        return new BusinessException(ErrorCode.BUSINESS_ERROR, message);
    }

    private record VehicleSnapshot(Long id, String plate) {
        private static final VehicleSnapshot EMPTY = new VehicleSnapshot(null, null);
    }
}
