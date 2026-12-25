package com.leo.erp.sales.order.service;

import com.leo.erp.common.support.ValidationMessages;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.BusinessStatusValidator;
import com.leo.erp.common.support.ManagedEntityItemSupport;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.common.support.TradeItemCalculator;
import com.leo.erp.common.support.MaterialResolver;
import com.leo.erp.common.support.TradeItemMaterialSupport;
import com.leo.erp.common.support.TradeMaterialSnapshot;
import com.leo.erp.master.api.CustomerQuery;
import com.leo.erp.master.api.ProjectQuery;
import com.leo.erp.sales.order.domain.entity.SalesOrder;
import com.leo.erp.sales.order.domain.entity.SalesOrderItem;
import com.leo.erp.sales.order.web.dto.SalesOrderItemRequest;
import com.leo.erp.sales.order.web.dto.SalesOrderRequest;
import com.leo.erp.system.company.api.CompanySettingQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import com.leo.erp.common.architecture.SanctionedStatusWriter;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.LongSupplier;

@Service
@SanctionedStatusWriter("状态写入是该类自身的受控业务入口（自带前置状态校验与下游守卫）")
public class SalesOrderApplyService {

    private static final Logger log = LoggerFactory.getLogger(SalesOrderApplyService.class);

    private final TradeItemMaterialSupport tradeItemMaterialSupport;
    private final SalesOrderSourceAllocationService sourceAllocationService;
    private final SalesOrderWeightResolver weightResolver;
    private final SalesOrderItemMapper salesOrderItemMapper;
    private final CustomerQuery customerQuery;
    private final ProjectQuery projectQuery;
    private final CompanySettingQuery companySettingService;

    public SalesOrderApplyService(TradeItemMaterialSupport tradeItemMaterialSupport,
                                  SalesOrderSourceAllocationService sourceAllocationService,
                                  SalesOrderWeightResolver weightResolver,
                                  SalesOrderItemMapper salesOrderItemMapper) {
        this(tradeItemMaterialSupport, sourceAllocationService, weightResolver, salesOrderItemMapper, null);
    }

    public SalesOrderApplyService(TradeItemMaterialSupport tradeItemMaterialSupport,
                                  SalesOrderSourceAllocationService sourceAllocationService,
                                  SalesOrderWeightResolver weightResolver,
                                  SalesOrderItemMapper salesOrderItemMapper,
                                  CustomerQuery customerQuery) {
        this(tradeItemMaterialSupport, sourceAllocationService, weightResolver, salesOrderItemMapper,
                customerQuery, null);
    }

    public SalesOrderApplyService(TradeItemMaterialSupport tradeItemMaterialSupport,
                                  SalesOrderSourceAllocationService sourceAllocationService,
                                  SalesOrderWeightResolver weightResolver,
                                  SalesOrderItemMapper salesOrderItemMapper,
                                  CustomerQuery customerQuery,
                                  CompanySettingQuery companySettingService) {
        this(tradeItemMaterialSupport, sourceAllocationService, weightResolver, salesOrderItemMapper,
                customerQuery, null, companySettingService);
    }

    @Autowired
    public SalesOrderApplyService(TradeItemMaterialSupport tradeItemMaterialSupport,
                                  SalesOrderSourceAllocationService sourceAllocationService,
                                  SalesOrderWeightResolver weightResolver,
                                  SalesOrderItemMapper salesOrderItemMapper,
                                  CustomerQuery customerQuery,
                                  ProjectQuery projectQuery,
                                  CompanySettingQuery companySettingService) {
        this.tradeItemMaterialSupport = tradeItemMaterialSupport;
        this.sourceAllocationService = sourceAllocationService;
        this.weightResolver = weightResolver;
        this.salesOrderItemMapper = salesOrderItemMapper;
        this.customerQuery = customerQuery;
        this.projectQuery = projectQuery;
        this.companySettingService = companySettingService;
    }

    void apply(SalesOrder entity, SalesOrderRequest request, LongSupplier nextIdSupplier) {
        CustomerQuery.CustomerSnapshot customer = requireCustomerSnapshot(
                request.customerId(),
                request.customerCode(),
                request.customerName(),
                request.projectName()
        );
        ProjectQuery.ProjectSnapshot project = requireProjectSnapshot(
                request.projectId(), request.projectName(), customer
        );
        String nextStatus = BusinessStatusValidator.normalizeWithDefault(
                request.status(),
                entity.getStatus() != null ? entity.getStatus() : StatusConstants.DRAFT,
                "销售订单状态",
                StatusConstants.ALLOWED_SALES_ORDER_STATUS
        );
        applyHeader(entity, request, nextStatus, customer, project);
        applyItems(entity, request, nextIdSupplier);
    }

    void validateCustomerSnapshot(SalesOrderRequest request) {
        CustomerQuery.CustomerSnapshot customer = requireCustomerSnapshot(
                request.customerId(),
                request.customerCode(),
                request.customerName(),
                request.projectName()
        );
        requireProjectSnapshot(request.projectId(), request.projectName(), customer);
    }

    void validateCustomerSnapshot(SalesOrder entity) {
        CustomerQuery.CustomerSnapshot customer = requireCustomerSnapshot(
                entity.getCustomerId(),
                entity.getCustomerCode(),
                entity.getCustomerName(),
                entity.getProjectName()
        );
        requireProjectSnapshot(entity.getProjectId(), entity.getProjectName(), customer);
    }

    private void applyHeader(SalesOrder entity,
                             SalesOrderRequest request,
                             String nextStatus,
                             CustomerQuery.CustomerSnapshot customer,
                             ProjectQuery.ProjectSnapshot project) {
        entity.setOrderNo(request.orderNo());
        if (entity.getDisplayNo() == null && entity.getId() != null) {
            entity.setDisplayNo(SalesOrderDisplayNo.derive(entity.getId()));
        }
        entity.setPurchaseInboundNo(request.purchaseInboundNo());
        entity.setPurchaseOrderNo(request.purchaseOrderNo());
        entity.setCustomerName(customer == null ? request.customerName() : trimToNull(customer.name()));
        entity.setProjectName(project != null
                ? trimToNull(project.name())
                : customer != null
                        ? trimToNull(customer.projectName())
                        : request.projectName());
        entity.setCustomerCode(customer == null ? request.customerCode() : trimToNull(customer.code()));
        entity.setCustomerId(customer == null ? null : customer.id());
        entity.setProjectId(project == null ? request.projectId() : project.id());
        entity.setDeliveryDate(request.deliveryDate());
        entity.setOrderDate(resolveOrderDate(entity.getOrderDate(), request.orderDate()));
        entity.setSalesName(request.salesName());
        applyProjectSettlementCompany(entity, request, project);
        entity.setStatus(nextStatus);
        entity.setRemark(request.remark());
    }

    private void applyItems(SalesOrder entity, SalesOrderRequest request, LongSupplier nextIdSupplier) {
        BigDecimal totalWeight = BigDecimal.ZERO;
        BigDecimal totalAmount = BigDecimal.ZERO;
        List<SalesOrderItem> managedItems = entity.getItems();
        SalesOrderSourceContext sourceContext = sourceAllocationService.prepareContext(
                request,
                entity.getId(),
                List.copyOf(managedItems)
        );
        List<SalesOrderItem> items = ManagedEntityItemSupport.syncById(
                new ArrayList<>(managedItems),
                request.items(),
                SalesOrderItem::getId,
                SalesOrderItemRequest::id,
                SalesOrderItem::new,
                nextIdSupplier,
                SalesOrderItem::setId
        );
        MaterialResolver materialResolver =
                tradeItemMaterialSupport.prepareResolver();
        for (int i = 0; i < request.items().size(); i++) {
            ItemTotals itemTotals = applyItem(
                    entity,
                    request.items().get(i),
                    items.get(i),
                    i + 1,
                    sourceContext,
                    materialResolver
            );
            totalWeight = totalWeight.add(itemTotals.weightTon());
            totalAmount = totalAmount.add(itemTotals.amount());
        }
        managedItems.clear();
        managedItems.addAll(items);
        managedItems.sort(Comparator.comparing(SalesOrderItem::getLineNo));
        entity.setPurchaseInboundNo(sourceContext.resolvePurchaseInboundNo());
        entity.setPurchaseOrderNo(sourceContext.resolvePurchaseOrderNo());
        entity.setTotalWeight(totalWeight);
        entity.setTotalAmount(TradeItemCalculator.scaleAmount(totalAmount));
    }

    /**
     * 销售订单货物明细金额小计（不含附加费用），作为销售订单总金额计算的唯一货物侧口径。
     */
    static BigDecimal sumGoodsAmount(SalesOrder order) {
        BigDecimal total = BigDecimal.ZERO;
        if (order != null && order.getItems() != null) {
            for (SalesOrderItem item : order.getItems()) {
                total = total.add(TradeItemCalculator.safeBigDecimal(item.getAmount()));
            }
        }
        return TradeItemCalculator.scaleAmount(total);
    }

    private ItemTotals applyItem(SalesOrder entity,
                                 SalesOrderItemRequest source,
                                 SalesOrderItem item,
                                 int lineNo,
                                 SalesOrderSourceContext sourceContext,
                                 MaterialResolver materialResolver) {
        var sourceInboundItem = sourceAllocationService.resolveSourceInbound(source, sourceContext);
        Long sourceMaterialId = sourceInboundItem == null ? null : sourceInboundItem.materialId();
        Long sourceWarehouseId = sourceInboundItem == null ? null : sourceInboundItem.warehouseId();
        TradeMaterialSnapshot material = materialResolver.resolve(
                source.materialId() == null ? sourceMaterialId : source.materialId(),
                source.materialCode(),
                lineNo
        );
        sourceAllocationService.validateLine(source, lineNo, sourceContext);
        BigDecimal pieceWeightTon = weightResolver.resolvePieceWeightTon(source, sourceContext);
        BigDecimal weightTon = weightResolver.resolveWeightTon(source, pieceWeightTon, sourceContext);
        Long effectiveWarehouseId = sourceWarehouseId == null ? source.warehouseId() : sourceWarehouseId;
        salesOrderItemMapper.applyItemFields(
                entity,
                source,
                item,
                lineNo,
                material.materialCode(),
                material,
                effectiveWarehouseId,
                weightTon,
                pieceWeightTon
        );
        item.setMaterialId(sourceMaterialId == null ? material.materialId() : sourceMaterialId);
        applyPurchaseSettlementCompany(item, source, sourceInboundItem);
        BigDecimal amount = TradeItemCalculator.calculateAmount(weightTon, source.unitPrice());
        item.setAmount(amount);
        sourceAllocationService.recordAllocation(source, weightTon, sourceContext);
        return new ItemTotals(weightTon, amount);
    }

    /**
     * 销售订单结算主体：**项目资料是唯一来源**。
     *
     * <p>历史行为在项目未配置主体时回退到「客户默认结算主体」；该字段已从客户资料下线，
     * 且同一客户下的项目常分属不同主体，用客户默认值兜底只会生成错误快照（打印模板按主体
     * 绑定，主体错了就选不到模板）。现在的口径：</p>
     * <ol>
     *   <li>项目已配置主体 → 必须与请求一致（请求带主体时校验），落项目快照；</li>
     *   <li>项目未配置主体但请求显式带了主体 → 用请求值（兼容无项目的单据）；</li>
     *   <li>项目存在却没配置主体、请求也没带 → 直接 422，提示去项目资料补齐；</li>
     *   <li>没有项目、也没有请求主体 → 保持空（这类单据只能用通用打印模板）。</li>
     * </ol>
     */
    private void applyProjectSettlementCompany(SalesOrder entity,
                                               SalesOrderRequest request,
                                               ProjectQuery.ProjectSnapshot project) {
        if (shouldPreserveExistingSettlementCompany(entity)) {
            return;
        }
        if (project != null && project.settlementCompanyId() != null) {
            if (request.settlementCompanyId() != null
                    && !java.util.Objects.equals(request.settlementCompanyId(), project.settlementCompanyId())) {
                throw new BusinessException(ErrorCode.BUSINESS_ERROR, "结算主体与所选项目不一致");
            }
            entity.setSettlementCompanyId(project.settlementCompanyId());
            entity.setSettlementCompanyName(project.settlementCompanyName());
            return;
        }
        SettlementCompanySnapshot requestedSettlementCompany = resolveRequestedSettlementCompany(request);
        if (requestedSettlementCompany.id() != null) {
            entity.setSettlementCompanyId(requestedSettlementCompany.id());
            entity.setSettlementCompanyName(requestedSettlementCompany.name());
            return;
        }
        if (project != null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "所选项目未配置结算主体，请先在项目资料中设置");
        }
        entity.setSettlementCompanyId(null);
        entity.setSettlementCompanyName(null);
    }

    private boolean shouldPreserveExistingSettlementCompany(SalesOrder entity) {
        if (entity.getSettlementCompanyId() == null) {
            return false;
        }
        return StatusConstants.AUDITED.equals(entity.getStatus())
                || StatusConstants.DELIVERY_VERIFICATION.equals(entity.getStatus())
                || StatusConstants.SALES_COMPLETED.equals(entity.getStatus());
    }

    private CustomerQuery.CustomerSnapshot requireCustomerSnapshot(Long requestedId,
                                                                   String requestedCode,
                                                                   String requestedName,
                                                                   String requestedProjectName) {
        if (customerQuery == null) {
            return null;
        }
        String customerCode = trimToNull(requestedCode);
        if (requestedId == null && customerCode == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "客户编码不能为空");
        }
        CustomerQuery.CustomerSnapshot customer;
        if (requestedId == null) {
            customer = customerQuery.findActiveByCode(customerCode)
                    .orElseThrow(() -> new BusinessException(ErrorCode.BUSINESS_ERROR, "客户编码不存在"));
            log.warn(
                    "identity fallback used: module=sales-order, field=customerId, "
                            + "reason=legacy-customer-code, resolvedId={}",
                    customer.id()
            );
        } else {
            customer = customerQuery.findActiveById(requestedId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.BUSINESS_ERROR, ValidationMessages.CUSTOMER_NOT_FOUND));
        }
        if (requestedId != null
                && customerCode != null
                && !java.util.Objects.equals(customerCode, trimToNull(customer.code()))) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "客户ID与客户编码不一致");
        }
        if (!java.util.Objects.equals(trimToNull(requestedName), trimToNull(customer.name()))) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "客户名称与客户主数据不一致");
        }
        if (projectQuery == null && !java.util.Objects.equals(
                trimToNull(requestedProjectName),
                trimToNull(customer.projectName())
        )) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "项目名称与客户主数据不一致");
        }
        return customer;
    }

    private ProjectQuery.ProjectSnapshot requireProjectSnapshot(
            Long requestedId,
            String requestedName,
            CustomerQuery.CustomerSnapshot customer
    ) {
        if (projectQuery == null) {
            return null;
        }
        ProjectQuery.ProjectSnapshot project;
        if (requestedId == null) {
            String customerCode = customer == null ? null : trimToNull(customer.code());
            String projectName = trimToNull(requestedName);
            if (customerCode == null || projectName == null) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "项目ID或项目名称不能为空");
            }
            List<ProjectQuery.ProjectSnapshot> matchingProjects = projectQuery
                    .findActiveByCustomerCodeAndNameOrderByCode(
                            customerCode,
                            projectName
                    );
            if (matchingProjects.size() > 1) {
                throw new BusinessException(
                        ErrorCode.BUSINESS_ERROR,
                        "项目名称对应多个项目，请选择项目ID"
                );
            }
            project = matchingProjects
                    .stream()
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(ErrorCode.BUSINESS_ERROR, ValidationMessages.PROJECT_NOT_FOUND));
            log.warn(
                    "identity fallback used: module=sales-order, field=projectId, "
                            + "reason=legacy-customer-code-project-name, resolvedId={}",
                    project.id()
            );
        } else {
            project = projectQuery.findActiveById(requestedId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.BUSINESS_ERROR, ValidationMessages.PROJECT_NOT_FOUND));
        }
        if (customer != null) {
            boolean belongsToAnotherCustomer = project.customerId() != null
                    ? !java.util.Objects.equals(project.customerId(), customer.id())
                    : !java.util.Objects.equals(
                            trimToNull(project.customerCode()),
                            trimToNull(customer.code())
                    );
            if (belongsToAnotherCustomer) {
                throw new BusinessException(ErrorCode.BUSINESS_ERROR, "项目不属于所选客户");
            }
        }
        String projectName = trimToNull(project.name());
        String requestedProjectName = trimToNull(requestedName);
        if (requestedProjectName != null && !java.util.Objects.equals(requestedProjectName, projectName)) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "项目ID与项目名称不一致");
        }
        return project;
    }

    private SettlementCompanySnapshot resolveRequestedSettlementCompany(SalesOrderRequest request) {
        Long settlementCompanyId = request.settlementCompanyId();
        if (settlementCompanyId == null) {
            return SettlementCompanySnapshot.EMPTY;
        }
        if (companySettingService == null) {
            return new SettlementCompanySnapshot(
                    settlementCompanyId,
                    trimToNull(request.settlementCompanyName())
            );
        }
        var company = companySettingService.requireActiveSettlementCompanySnapshot(settlementCompanyId);
        return new SettlementCompanySnapshot(company.id(), company.name());
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private void applyPurchaseSettlementCompany(
            SalesOrderItem item,
            SalesOrderItemRequest request,
            com.leo.erp.purchase.api.PurchaseItemQueryAppService.SourceInboundItemRecord sourceInboundItem
    ) {
        if (sourceInboundItem != null) {
            item.setSettlementCompanyId(sourceInboundItem.settlementCompanyId());
            item.setSettlementCompanyName(sourceInboundItem.settlementCompanyName());
            return;
        }
        if (request.sourcePurchaseOrderItemId() != null) {
            return;
        }
        item.setSettlementCompanyId(null);
        item.setSettlementCompanyName(null);
    }

    private record ItemTotals(BigDecimal weightTon, BigDecimal amount) {
    }

    private record SettlementCompanySnapshot(Long id, String name) {
        private static final SettlementCompanySnapshot EMPTY = new SettlementCompanySnapshot(null, null);
    }

    /**
     * 报单日期(取价基准 ORDER 的锚点): 请求给了就用请求值; 未给时保留实体原值(更新场景不覆盖历史);
     * 两者都没有(新建单据的老调用方)则落到当天 —— 与 so_sales_order.order_date 的 DEFAULT CURRENT_DATE 一致。
     */
    static LocalDate resolveOrderDate(LocalDate current, LocalDate requested) {
        if (requested != null) {
            return requested;
        }
        return current != null ? current : LocalDate.now();
    }
}
