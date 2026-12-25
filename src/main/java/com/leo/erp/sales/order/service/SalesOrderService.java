package com.leo.erp.sales.order.service;

import com.leo.erp.security.permission.StatusTransitionPermissionGuard;
import com.leo.erp.common.support.ValidationMessages;
import com.leo.erp.common.support.ModuleKeys;
import com.leo.erp.common.api.PageFilter;
import com.leo.erp.common.api.PageQuery;
import com.leo.erp.common.charge.service.DocumentChargeItemService;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.service.CrudStatusGuard;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.common.support.StatusTransition;
import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.common.transaction.OptimisticLockRetryExecutor;
import com.leo.erp.common.web.ResourceVersionPrecondition;
import com.leo.erp.sales.order.config.SalesOrderRetryProperties;
import com.leo.erp.sales.order.domain.entity.SalesOrder;
import com.leo.erp.sales.order.domain.entity.SalesOrderItem;
import com.leo.erp.sales.order.repository.SalesOrderItemRepository;
import com.leo.erp.sales.order.repository.SalesOrderRepository;
import com.leo.erp.sales.order.web.dto.SalesOrderItemRequest;
import com.leo.erp.sales.order.web.dto.SalesOrderRequest;
import com.leo.erp.sales.order.web.dto.SalesOrderResponse;
import com.leo.erp.security.permission.PermissionChecker;
import com.leo.erp.security.permission.PermissionCodes;
import com.leo.erp.security.support.SecurityPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Service
public class SalesOrderService {

    private static final String MODULE_KEY = ModuleKeys.SALES_ORDER;
    private static final CrudStatusGuard<SalesOrder> STATUS_GUARD = CrudStatusGuard.forStatusAwareEntities();
    private static final Logger log = LoggerFactory.getLogger(SalesOrderService.class);

    private final SnowflakeIdGenerator idGenerator;
    private final SalesOrderRepository repository;
    private final SalesOrderItemRepository salesOrderItemRepository;
    private final DocumentChargeItemService documentChargeItemService;
    private final SalesOrderQueryService queryService;
    private final SalesOrderMutationGuardService mutationGuardService;
    private final SalesOrderWorkflowService workflowService;
    private final PermissionChecker permissionChecker;
    private final SalesOrderPriceRuleService priceRuleService;
    /** 同一单据并发写的有界乐观锁重试；配置来自 {@code leo.sales-order.retry.*}，启动期固定。 */
    private final OptimisticLockRetryExecutor optimisticLockRetry;

    @Autowired
    public SalesOrderService(SalesOrderRepository repository,
                             SnowflakeIdGenerator idGenerator,
                             DocumentChargeItemService documentChargeItemService,
                             SalesOrderQueryService queryService,
                             SalesOrderMutationGuardService mutationGuardService,
                             SalesOrderWorkflowService workflowService,
                             PermissionChecker permissionChecker,
                             SalesOrderPriceRuleService priceRuleService,
                             TransactionTemplate transactionTemplate,
                             SalesOrderRetryProperties retryProperties,
                             SalesOrderItemRepository salesOrderItemRepository) {
        this.idGenerator = idGenerator;
        this.repository = repository;
        this.salesOrderItemRepository = salesOrderItemRepository;
        this.documentChargeItemService = documentChargeItemService;
        this.queryService = queryService;
        this.mutationGuardService = mutationGuardService;
        this.workflowService = workflowService;
        this.permissionChecker = permissionChecker;
        this.priceRuleService = priceRuleService;
        this.optimisticLockRetry = new OptimisticLockRetryExecutor(
                transactionTemplate,
                retryProperties.getMaxAttempts(),
                Duration.ofMillis(retryProperties.getBackoffMillis()));
    }

    @Transactional(readOnly = true)
    public Page<SalesOrderResponse> page(PageQuery query, PageFilter filter, String productKeyword) {
        return page(query, filter, productKeyword, null);
    }

    @Transactional(readOnly = true)
    public Page<SalesOrderResponse> page(PageQuery query, PageFilter filter, String productKeyword, Boolean pendingOnly) {
        return queryService.page(query, filter, productKeyword, pendingOnly);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Page<SalesOrderResponse> outboundImportCandidates(PageQuery query, PageFilter filter) {
        return queryService.outboundImportCandidates(query, filter);
    }

    @Transactional(readOnly = true)
    public SalesOrderResponse detail(Long id) {
        return toDetailResponse(requireDetailEntity(id));
    }

    /**
     * 创建单据。未纳入乐观锁重试：新实体走 INSERT，冲突形态是订单号唯一键冲突
     * （{@code DataIntegrityViolationException}），按约定唯一键冲突禁止重试；
     * 内部审核分支自调用 {@link #updateStatus} 时执行器检测到本方法的活动事务，
     * 直接参与而不新开事务，与改造前的自调用语义一致。
     */
    @Transactional
    public SalesOrderResponse create(SalesOrderRequest request) {
        SalesOrderResponse created = createOrder(
                request.audit() ? withStatus(request, StatusConstants.DRAFT) : request);
        documentChargeItemService.sync(MODULE_KEY, created.id(), request.chargeItems());
        recalculateTotalAmount(created.id());
        if (request.audit()) {
            updateStatus(created.id(), StatusConstants.AUDITED);
        }
        // 新建路径同样在费用同步、合计重算与审核分支之后 flush 并重新装配，
        // 避免客户端拿到旧 @Version、空 chargeItems 或未含附加费用的 totalAmount。
        return refreshedDetail(created.id());
    }

    /**
     * 整体替换写路径（{@code PUT /api/v2.0/sales-orders/{id}}），带服务端有界乐观锁重试。
     *
     * <p><b>为什么不再声明 {@code @Transactional}：</b>事务改由 {@link OptimisticLockRetryExecutor}
     * 通过 {@link TransactionTemplate} 为「每次尝试」单独开启——只有把事务边界放进重试循环内部，
     * 冲突后的重试才能拿到干净的新事务、重新加载实体并重放整段写逻辑（费用同步、合计重算、审核分支）；
     * 若保留 {@code @Transactional}，事务会在进入重试循环之前开启，重试无法形成独立事务，
     * 且 commit 阶段的冲突也脱离重试循环。方法体本身仍在单个事务内原子执行，语义与改造前一致。
     *
     * <p><b>自调用语义：</b>{@code request.audit()} 分支内部自调用 {@link #updateStatus} 时，
     * 执行器检测到活动事务会直接执行原逻辑（不新开事务、不重试），与改造前「自调用参与外层事务」完全一致。
     *
     * <p><b>版本前置条件：</b>{@code expectedVersion} 来自 {@code X-Resource-Version}，在每次尝试加载实体后与 {@code @Version} 比对：不一致抛 412
     * （{@link ErrorCode#PRECONDITION_FAILED}），因此「A 打开表单 → B 保存 → A 保存」不再静默覆盖。
     * 重试语义仍成立：冲突重试用的是新事务里重新加载的实体版本，客户端期望版本不变。</p>
     *
     * <p><b>副作用：</b>费用同步、合计修正、状态发布全部发生在同一事务内，失败整体回滚；
     * 领域事件由 {@code @ApplicationModuleListener}（AFTER_COMMIT）在提交成功后投递，
     * 失败的尝试不会重复发布事件/日志。重试仅识别乐观锁异常，耗尽后原样抛出 → 409（现状不变）。
     */
    public SalesOrderResponse update(Long id, SalesOrderRequest request, Long expectedVersion) {
        return optimisticLockRetry.execute("sales-order.update",
                () -> doUpdate(id, request, expectedVersion));
    }

    /**
     * {@link #update} 的整段写逻辑（在执行器开启的事务内运行，可被完整重放）。
     */
    private SalesOrderResponse doUpdate(Long id, SalesOrderRequest request, Long expectedVersion) {
        updateOrder(id, request.audit() ? withStatus(request, StatusConstants.DRAFT) : request,
                expectedVersion);
        documentChargeItemService.sync(MODULE_KEY, id, request.chargeItems());
        recalculateTotalAmount(id);
        if (request.audit()) {
            updateStatus(id, StatusConstants.AUDITED);
        }
        // 写路径收尾必须「flush 后重新装配」：合计/费用修正会再次推进 @Version，
        // 直接返回中途快照会让客户端拿到旧版本，下一次保存必然 412。
        return refreshedDetail(id);
    }

    /**
     * 保存并确认交付核定（{@code POST /api/v2.0/sales-orders/{id}/delivery-verifications}）。
     *
     * <p>与 PUT 同属「整体替换同一单据」的写路径，冲突画像一致，故同样纳入有界乐观锁重试：
     * 每次尝试在新事务中重新加载单据、重放替换 + 价格规定 + 完成销售的整段逻辑，
     * 任一环节失败即整体回滚，不会留下半张单据或重复的完成事件。
     */
    public SalesOrderResponse updateAndComplete(Long id, SalesOrderRequest request) {
        return optimisticLockRetry.execute("sales-order.updateAndComplete",
                () -> doUpdateAndComplete(id, request));
    }

    /**
     * {@link #updateAndComplete} 的整段写逻辑（在执行器开启的事务内运行，可被完整重放）。
     */
    private SalesOrderResponse doUpdateAndComplete(Long id, SalesOrderRequest request) {
        // 交付核定端点不在本轮「订单版本前置条件」覆盖范围（它只做状态迁移 + 保存，
        // 不承诺整体替换语义），因此这里不传期望版本；若后续纳入，把 expectedVersion 一并透传即可。
        updateOrder(id, withStatus(request, StatusConstants.DELIVERY_VERIFICATION), null);
        documentChargeItemService.sync(MODULE_KEY, id, request.chargeItems());
        // 应用交付核定所选价格规定: 校验归属、快照到单据、记录项目上次使用。
        SalesOrder order = requireEntity(id);
        recalculateTotalAmount(order, id);
        priceRuleService.applyPriceRule(order, request.priceRuleId());
        // 取价过程快照: 记录本次按哪个基准日/实际取价日/时段赋价, 历史单据不随项目配置变更而失真。
        priceRuleService.applyPricingSnapshot(order, request);
        repository.save(order);
        return completeSalesOrder(id);
    }

    /**
     * 状态迁移（{@code PATCH /api/v2.0/sales-orders/{id}/status}），带服务端有界乐观锁重试。
     *
     * <p><b>为何纳入：</b>并发审核/反审核打在同一单据上时同样会触发 {@code @Version} 冲突，
     * 且状态写是「读当前状态 → 校验迁移表 → 写入」的整段逻辑，冲突后在新事务中重放是安全的。
     *
     * <p><b>自调用语义：</b>{@link #create} 与 {@link #doUpdate} 的审核分支都会自调用本方法；
     * 此时已存在活动事务，执行器直接执行原逻辑——不新开事务、不重试，参与外层事务的行为与
     * 改造前（{@code @Transactional} 被自调用绕过、直接加入外层事务）逐字一致。
     *
     * <p><b>事件不重复：</b>{@code publishStatusChanged} 走的领域事件是
     * {@code @ApplicationModuleListener}（AFTER_COMMIT + REQUIRES_NEW）投递：失败尝试随事务回滚、
     * 事件被丢弃，只有成功提交的那次尝试投递一次，重试不会造成重复状态变更日志。
     */
    public SalesOrderResponse updateStatus(Long id, String status) {
        return optimisticLockRetry.execute("sales-order.updateStatus",
                () -> doUpdateStatusWithPublish(id, status));
    }

    /**
     * {@link #updateStatus} 的整段写逻辑（在执行器开启的事务内运行，可被完整重放）。
     */
    private SalesOrderResponse doUpdateStatusWithPublish(Long id, String status) {
        SalesOrder order = requireEntity(id);
        String currentStatus = order.getStatus();
        SalesOrderResponse response = doUpdateStatus(id, status);
        if (!Objects.equals(currentStatus, response.status())) {
            workflowService.publishStatusChanged(order, currentStatus, response.status());
        }
        return response;
    }

    /**
     * 完成销售（专用子资源端点）。暂未纳入乐观锁重试：与「整体替换同一单据」并发的主冲突面
     * 已由 {@link #updateAndComplete} 的重试边界覆盖；本方法如需接入，按同一模式改造
     * （去掉 {@code @Transactional}、改由执行器包裹整段逻辑）即可，语义安全性同样成立。
     */
    @Transactional
    public SalesOrderResponse completeSalesOrder(Long id) {
        SalesOrder order = repository.findForUpdateByIdAndDeletedFlagFalse(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, notFoundMessage()));
        assertOwnedByCurrentUser(order);
        return workflowService.completeSalesOrder(order);
    }

    /**
     * 软删除单据。未纳入乐观锁重试：删除端点不在压测暴露的冲突面内（整体替换才是热点），
     * 且删除后的重复重放需要额外评估幂等性；接入方式与完成销售一致。
     */
    @Transactional
    public void delete(Long id) {
        SalesOrder entity = requireEntity(id);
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
    private SalesOrderResponse createOrder(SalesOrderRequest request) {
        SalesOrder entity = newEntity();
        long entityId = idGenerator.nextId();
        assignId(entity, entityId);
        SalesOrderRequest normalized = normalizeCreateRequest(request, entityId);
        validateCreate(normalized);
        apply(entity, normalized);
        STATUS_GUARD.assertRequestDidNotWriteFinalStatus(entity);
        SalesOrderResponse response = toSavedResponse(saveCreatedEntity(entity, normalized));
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
    private SalesOrderResponse updateOrder(Long id, SalesOrderRequest request, Long expectedVersion) {
        SalesOrder entity = requireEntity(id);
        ResourceVersionPrecondition.verify(expectedVersion, entity.getVersion(), "销售订单");
        SalesOrderRequest normalized = normalizeUpdateRequest(entity, request);
        STATUS_GUARD.assertEditAllowed(entity, allowProtectedStatusUpdate(entity, normalized));
        assertUnitPriceChangeAllowed(entity, normalized);
        validateUpdate(entity, normalized);
        Optional<String> currentStatus = STATUS_GUARD.resolveStatus(entity);
        apply(entity, normalized);
        STATUS_GUARD.assertRequestStatusTransitionAllowed(entity, currentStatus, allowedStatusTransitions());
        if (!allowRequestToWriteFinalStatus(entity, normalized, currentStatus)) {
            STATUS_GUARD.assertRequestDidNotWriteFinalStatus(entity);
        }
        SalesOrderResponse response = toSavedResponse(saveUpdatedEntity(entity, normalized));
        log.info("{} updated: id={}", entity.getClass().getSimpleName(), id);
        return response;
    }

    /**
     * 字段级写权限校验：无 {@code sales-orders:update:unit-price} 时，禁止在更新中改动
     * 既有明细的单价，也禁止通过省略或伪造明细 {@code id}（删旧加新/新增非零单价行）绕过单价写权限；
     * 允许保持既有明细 {@code id} 与原单价不变的常规编辑，以及新增单价为 0（待定价）的明细行。
     */
    private void assertUnitPriceChangeAllowed(SalesOrder entity, SalesOrderRequest request) {
        if (permissionChecker.has(PermissionCodes.SALES_ORDERS_UPDATE_UNIT_PRICE)) {
            return;
        }
        if (request.items() == null || entity.getItems() == null) {
            return;
        }
        Map<Long, BigDecimal> existingPriceById = new HashMap<>();
        for (SalesOrderItem item : entity.getItems()) {
            if (item.getId() != null) {
                existingPriceById.put(
                        item.getId(),
                        item.getUnitPrice() == null ? BigDecimal.ZERO : item.getUnitPrice()
                );
            }
        }
        for (SalesOrderItemRequest item : request.items()) {
            if (item == null) {
                continue;
            }
            BigDecimal next = item.unitPrice() == null ? BigDecimal.ZERO : item.unitPrice();
            if (item.id() == null || !existingPriceById.containsKey(item.id())) {
                if (next.compareTo(BigDecimal.ZERO) != 0) {
                    throw new AccessDeniedException(
                            "缺少权限: " + PermissionCodes.SALES_ORDERS_UPDATE_UNIT_PRICE);
                }
                continue;
            }
            BigDecimal previous = existingPriceById.get(item.id());
            if (previous.compareTo(next) != 0) {
                throw new AccessDeniedException(
                        "缺少权限: " + PermissionCodes.SALES_ORDERS_UPDATE_UNIT_PRICE);
            }
        }
    }

    /**
     * 基类 updateStatus 的显式内联：等值短路 → 迁移表校验 → beforeStatusUpdate → 写状态 → 状态保存。
     */
    private SalesOrderResponse doUpdateStatus(Long id, String status) {
        SalesOrder entity = requireEntity(id);
        String currentStatus = STATUS_GUARD.resolveStatus(entity).orElse("");
        String nextStatus = STATUS_GUARD.normalizeRequiredStatus(status);
        if (currentStatus.equals(nextStatus)) {
            return toSavedResponse(entity);
        }
        StatusTransitionPermissionGuard.requireForTransition(MODULE_KEY, currentStatus, nextStatus);
        STATUS_GUARD.validateStatusTransition(allowedStatusTransitions(), currentStatus, nextStatus);
        beforeStatusUpdate(entity, currentStatus, nextStatus);
        STATUS_GUARD.writeStatus(entity, nextStatus);
        SalesOrderResponse response = toSavedResponse(saveStatusEntity(entity));
        log.info(
                "{} status updated: id={}, {} -> {}",
                entity.getClass().getSimpleName(),
                id,
                currentStatus,
                nextStatus
        );
        return response;
    }

    protected void validateCreate(SalesOrderRequest request) {
        if (repository.existsByOrderNoAndDeletedFlagFalse(request.orderNo())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "销售订单号已存在");
        }
        String requestedStatus = normalizeStatus(request.status());
        if (!requestedStatus.isEmpty() && !StatusConstants.DRAFT.equals(requestedStatus)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "新销售订单只能保存为草稿，审核必须通过状态操作完成");
        }
        // 采购范围校验放在最后: 单号/状态这类「请求本身不合法」的问题优先于业务约定,
        // 也避免与权限无关的用户从错误文案里读到项目配置。
        mutationGuardService.assertProjectScopeAllowed(request);
    }

    protected void validateUpdate(SalesOrder entity, SalesOrderRequest request) {
        assertOwnedByCurrentUser(entity);
        if (!entity.getOrderNo().equals(request.orderNo()) && repository.existsByOrderNoAndDeletedFlagFalse(request.orderNo())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "销售订单号已存在");
        }
        // 同上: 所有权与单号唯一性先判, 最后才判项目采购范围。
        mutationGuardService.assertProjectScopeAllowed(request);
    }

    private void assertOwnedByCurrentUser(SalesOrder order) {
        Long currentUserId = requireCurrentUserId();
        Long ownerUserId = order.getOwnerUserId() == null ? order.getCreatedBy() : order.getOwnerUserId();
        if (!Objects.equals(ownerUserId, currentUserId)) {
            // 业务所有权是领域不变量，与创建审计和功能授权无关。
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能编辑本人负责的销售订单");
        }
    }

    private Long requireCurrentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof SecurityPrincipal principal)
                || principal.id() == null) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无法识别当前登录账号");
        }
        return principal.id();
    }

    private SalesOrderRequest normalizeCreateRequest(SalesOrderRequest request, long entityId) {
        return new SalesOrderRequest(
                resolveCreateBusinessNo(entityId),
                request.purchaseInboundNo(),
                request.purchaseOrderNo(),
                request.customerCode(),
                request.customerId(),
                request.customerName(),
                request.projectId(),
                request.projectName(),
                request.settlementCompanyId(),
                request.settlementCompanyName(),
                request.deliveryDate(),
                request.orderDate(),
                request.salesName(),
                request.status(),
                request.remark(),
                request.priceRuleId(),
                request.priceTargetDate(),
                request.priceQuoteDate(),
                request.priceQuotePeriod(),
                request.priceDateBasis(),
                request.priceDateOffsetDays(),
                request.priceClosedSettleDirection(),
                request.priceClosedSettleDays(),
                request.items(),
                request.chargeItems(),
                request.audit()
        );
    }

    /**
     * 单据总金额唯一权威公式：totalAmount = sum(货物明细金额) + sum(附加费用金额)；totalWeight 永远仅货物。
     * 直接按当前货物明细与已同步附加费用全量重算，避免差额扣减导致重复扣除旧费用。
     */
    private void recalculateTotalAmount(Long orderId) {
        recalculateTotalAmount(requireEntity(orderId), orderId);
    }

    private void recalculateTotalAmount(SalesOrder order, Long orderId) {
        BigDecimal goodsTotal = SalesOrderApplyService.sumGoodsAmount(order);
        BigDecimal currentExpense = TradeItemCalculator.safeBigDecimal(
                documentChargeItemService.sumAmount(documentChargeItemService.list(MODULE_KEY, orderId)));
        order.setTotalAmount(TradeItemCalculator.scaleAmount(goodsTotal.add(currentExpense)));
    }

    private SalesOrderRequest withStatus(SalesOrderRequest request, String status) {
        return new SalesOrderRequest(
                request.orderNo(),
                request.purchaseInboundNo(),
                request.purchaseOrderNo(),
                request.customerCode(),
                request.customerId(),
                request.customerName(),
                request.projectId(),
                request.projectName(),
                request.settlementCompanyId(),
                request.settlementCompanyName(),
                request.deliveryDate(),
                request.orderDate(),
                request.salesName(),
                status,
                request.remark(),
                request.priceRuleId(),
                request.priceTargetDate(),
                request.priceQuoteDate(),
                request.priceQuotePeriod(),
                request.priceDateBasis(),
                request.priceDateOffsetDays(),
                request.priceClosedSettleDirection(),
                request.priceClosedSettleDays(),
                request.items(),
                request.chargeItems(),
                request.audit()
        );
    }

    private SalesOrderRequest normalizeUpdateRequest(SalesOrder entity, SalesOrderRequest request) {
        assertOrdinaryUpdateKeepsStatus(entity.getStatus(), request.status());
        return new SalesOrderRequest(
                entity.getOrderNo(),
                hasLegacyPurchaseSource(entity) ? entity.getPurchaseInboundNo() : request.purchaseInboundNo(),
                hasLegacyPurchaseSource(entity) ? entity.getPurchaseOrderNo() : request.purchaseOrderNo(),
                request.customerCode(),
                request.customerId(),
                request.customerName(),
                request.projectId(),
                request.projectName(),
                request.settlementCompanyId(),
                request.settlementCompanyName(),
                request.deliveryDate(),
                request.orderDate(),
                request.salesName(),
                entity.getStatus(),
                request.remark(),
                request.priceRuleId(),
                request.priceTargetDate(),
                request.priceQuoteDate(),
                request.priceQuotePeriod(),
                request.priceDateBasis(),
                request.priceDateOffsetDays(),
                request.priceClosedSettleDirection(),
                request.priceClosedSettleDays(),
                request.items(),
                request.chargeItems(),
                request.audit()
        );
    }

    private boolean hasLegacyPurchaseSource(SalesOrder entity) {
        return entity.getItems().stream()
                .anyMatch(item -> item.getSourcePurchaseOrderItemId() != null);
    }

    private void assertOrdinaryUpdateKeepsStatus(String currentStatus, String requestedStatus) {
        String normalizedRequestedStatus = normalizeStatus(requestedStatus);
        if (!normalizedRequestedStatus.isEmpty() && !Objects.equals(currentStatus, normalizedRequestedStatus)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "销售订单状态只能通过审核、反审核或完成销售操作变更");
        }
    }

    protected void beforeDelete(SalesOrder entity) {
        assertOwnedByCurrentUser(entity);
        mutationGuardService.assertDeletable(entity);
    }

    protected void afterDelete(SalesOrder entity) {
        // 软删除后解绑本单明细的两个上游来源引用(与 V203/V204 同口径): 已删除的销售订单
        // 不应再通过 RESTRICT 外键阻止采购订单/采购入库改单。只写本模块的表。
        int detached = salesOrderItemRepository.detachSourceReferencesOfDeletedOrder(entity.getId());
        log.debug("detached source references of deleted sales order: id={}, rows={}", entity.getId(), detached);
        documentChargeItemService.removeAll(MODULE_KEY, entity.getId());
        workflowService.publishDeleted(entity);
    }

    protected void beforeStatusUpdate(SalesOrder entity, String currentStatus, String nextStatus) {
        assertOwnedByCurrentUser(entity);
        mutationGuardService.assertStatusTransitionAllowed(entity, currentStatus, nextStatus);
    }

    private SalesOrder newEntity() {
        SalesOrder order = new SalesOrder();
        order.setOwnerUserId(requireCurrentUserId());
        return order;
    }

    private void assignId(SalesOrder entity, Long id) {
        entity.setId(id);
    }

    private Optional<SalesOrder> findActiveEntity(Long id) {
        return repository.findByIdAndDeletedFlagFalse(id);
    }

    private Optional<SalesOrder> findVisibleEntity(Long id) {
        return repository.findById(id);
    }

    private String notFoundMessage() {
        return "销售订单不存在";
    }

    private boolean allowViewingDeletedRecords() {
        return true;
    }

    private Set<StatusTransition> allowedStatusTransitions() {
        return StatusConstants.SALES_ORDER_TRANSITIONS;
    }

    protected boolean allowRequestToWriteFinalStatus(SalesOrder entity,
                                                     SalesOrderRequest request,
                                                     Optional<String> currentStatus) {
        return currentStatus.filter(StatusConstants.DELIVERY_VERIFICATION::equals).isPresent()
                && StatusConstants.DELIVERY_VERIFICATION.equals(request.status())
                && StatusConstants.DELIVERY_VERIFICATION.equals(entity.getStatus());
    }

    private boolean allowProtectedStatusUpdate(SalesOrder entity, SalesOrderRequest request) {
        return mutationGuardService.allowsProtectedUpdate(entity, request);
    }

    protected void apply(SalesOrder entity, SalesOrderRequest request) {
        workflowService.apply(entity, request, this::nextId);
    }

    private SalesOrder saveEntity(SalesOrder entity) {
        return workflowService.save(entity);
    }

    protected SalesOrder saveCreatedEntity(SalesOrder entity, SalesOrderRequest request) {
        return workflowService.saveCreated(entity, request);
    }

    protected SalesOrder saveUpdatedEntity(SalesOrder entity, SalesOrderRequest request) {
        return workflowService.saveUpdated(entity, request);
    }

    protected SalesOrder saveStatusEntity(SalesOrder entity) {
        return workflowService.saveStatus(entity);
    }

    private SalesOrderResponse toDetailResponse(SalesOrder entity) {
        return queryService.toDetailResponse(entity);
    }

    private SalesOrderResponse toSavedResponse(SalesOrder entity) {
        return toDetailResponse(entity);
    }

    /**
     * 写路径收尾：先 flush 把 {@code @Version} 推进到本事务的最终值，再重新装配详情。
     *
     * <p><b>为什么必须 flush：</b>{@code @Version} 在 flush 时才自增。整体替换写路径里
     * 「保存单据 → 同步附加费用 → 重算合计」会连续写同一实体，若直接返回中途装配的响应，
     * 客户端拿到的是**旧版本号**，下一次保存必然 412（提示刷新），等于把版本前置条件变成死循环。</p>
     *
     * <p><b>为什么重新装配而不是改中间 DTO 的 version：</b>合计/状态/费用在收尾阶段都可能变化，
     * 只改版本号会让响应里其它字段与被推进的版本不自洽；重新映射一次以持久层状态为准。</p>
     */
    private SalesOrderResponse refreshedDetail(Long id) {
        repository.flush();
        return toDetailResponse(requireEntity(id));
    }

    private SalesOrder requireEntity(Long id) {
        return findActiveEntity(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, notFoundMessage()));
    }

    private SalesOrder requireDetailEntity(Long id) {
        if (allowViewingDeletedRecords()) {
            return findVisibleEntity(id)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, notFoundMessage()));
        }
        return requireEntity(id);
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

    /** 归一化为稳定 code：兼容旧中文 label。 */
    private String normalizeStatus(String value) {
        String code = StatusConstants.toCode(value);
        return code == null ? "" : code;
    }

}
