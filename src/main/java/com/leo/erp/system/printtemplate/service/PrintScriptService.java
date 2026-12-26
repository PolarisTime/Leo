package com.leo.erp.system.printtemplate.service;

import com.leo.erp.common.api.ApiVersion;
import com.leo.erp.common.api.PageQuery;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.ModuleKeys;
import com.leo.erp.common.support.PrecisionConstants;
import com.leo.erp.system.printtemplate.api.PrintItemSplitter;
import com.leo.erp.system.printtemplate.domain.entity.PrintTemplate;
import com.leo.erp.system.printtemplate.repository.PrintTemplateRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

@Slf4j
@Service
public class PrintScriptService {

    private static final String SALES_ORDER_MODULE = ModuleKeys.SALES_ORDER;
    private static final String FREIGHT_STATEMENT_MODULE = ModuleKeys.FREIGHT_STATEMENT;
    private static final String PDF_FORM_TEMPLATE_TYPE = "PDF_FORM";
    private static final String GROUP_HEADER_SOURCE = "source";
    private static final String GROUP_HEADER_PROJECT = "project";

    private final PrintTemplateRepository templateRepository;
    private final PrintRecordDataProvider dataProvider;
    private final PrintRecordEnricher recordEnricher;
    private final PrintRecordLayoutPreparer layoutPreparer;
    private final PrintLayoutLodopRenderer layoutLodopRenderer;
    private final PrintRuntimeProperties runtimeProperties;
    private final PrintRecordAuthorization recordAuthorization;
    private final PrintSpecLengthResolver specLengthResolver;
    private final PrintChargeRowPreparer chargeRowPreparer;

    public PrintScriptService(
            PrintTemplateRepository templateRepository,
            PrintRecordDataProvider dataProvider,
            PrintRecordEnricher recordEnricher,
            PrintRecordLayoutPreparer layoutPreparer,
            PrintLayoutLodopRenderer layoutLodopRenderer,
            PrintRuntimeProperties runtimeProperties,
            PrintRecordAuthorization recordAuthorization,
            PrintSpecLengthResolver specLengthResolver,
            PrintChargeRowPreparer chargeRowPreparer
    ) {
        this.templateRepository = templateRepository;
        this.dataProvider = dataProvider;
        this.recordEnricher = recordEnricher;
        this.layoutPreparer = layoutPreparer;
        this.layoutLodopRenderer = layoutLodopRenderer;
        this.runtimeProperties = runtimeProperties;
        this.recordAuthorization = recordAuthorization;
        this.specLengthResolver = specLengthResolver;
        this.chargeRowPreparer = chargeRowPreparer;
    }

    /** Load record + items from DB, return raw template + data for frontend rendering. */
    @Transactional(readOnly = true)
    public Map<String, Object> generateFromRecord(String templateId, String moduleKey, Long recordId) {
        return generateFromRecord(templateId, moduleKey, recordId, PrintRenderOptions.defaults(), null);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> generateFromRecord(String templateId, String moduleKey, Long recordId, PrintRenderOptions options) {
        return generateFromRecord(templateId, moduleKey, recordId, options, null);
    }

    @Transactional(readOnly = true)
    Map<String, Object> generateFromRecord(
            String templateId,
            String moduleKey,
            Long recordId,
            PrintRenderOptions options,
            PrintOutput.Kind expectedKind
    ) {
        PrintTemplate template = templateRepository.findByIdAndDeletedFlagFalse(parseTemplateId(templateId))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "打印模板不存在"));
        if (!"ACTIVE".equals(template.getStatus())) {
            throw new BusinessException(ErrorCode.BUSINESS_ERROR, "打印模板已禁用");
        }

        if (!moduleKey.equals(template.getBillType())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "打印模板与当前模块不匹配");
        }
        // 全局打印权限不区分模块: 必须再校验被打印模块的读取权限, 否则可借打印读取无权模块的数据。
        recordAuthorization.requireReadable(moduleKey);
        dataProvider.requireSupported(moduleKey);
        // 在读取单据与渲染 PDF 之前校验模板表示类型，避免 406 路径空耗查询与 PDF 渲染开销。
        assertExpectedKind(template, expectedKind);
        // loadRecord 内部一次查询完成存在性校验与数据加载，记录不存在时抛 NOT_FOUND
        PrintRecordData recordData = dataProvider.loadRecord(moduleKey, recordId);
        Map<String, String> data = recordData.data();
        List<Map<String, String>> items = recordData.items();

        List<Map<String, Object>> preloadedChargeItems = null;
        if (recordEnricher.needsChargeItems(moduleKey)
                || chargeRowPreparer.needsChargeRows(template.getTemplateHtml())) {
            preloadedChargeItems = loadChargeItemsSafely(moduleKey, recordId);
        }
        recordEnricher.enrich(moduleKey, data, items, preloadedChargeItems);
        assertTemplateMatchesSettlementCompany(template, data);
        items = applyItemSelection(items, options);
        items = applyItemOrder(items, options);
        applyPrintOptions(data, items, options);
        // 分批打印的「本次打印件数」在同款合并前按行缩放，合并后合计自动准确汇总本次数量/重量/金额。
        items = PrintItemSplitter.applyQuantityOverrides(
                items, options == null ? null : options.itemQuantitiesByItemId());
        Set<String> splitItemIds = options == null || options.splitItemIds() == null
                ? null
                : new HashSet<>(options.splitItemIds());
        if (shouldMergeEquivalentItems(moduleKey, options)) {
            items = PrintRecordItemMerger.mergeEquivalentItems(items, splitItemIds);
        }
        // 拆分必须发生在合并之后：拆分行共享同一明细键，提前拆分会被合并回一行。
        items = PrintItemSplitter.splitItems(
                items, options == null ? null : options.splitPieceCount(), splitItemIds);
        // 附加费用行必须排在合并/拆分之后追加：费用行没有货物明细字段，不能参与合并、拆分与合计。
        items = chargeRowPreparer.appendChargeRows(
                moduleKey, recordId, template.getTemplateHtml(), items, preloadedChargeItems);
        items = layoutPreparer.prepare(moduleKey, template.getTemplateName(), template.getTemplateHtml(), data, items);
        if (FREIGHT_STATEMENT_MODULE.equals(moduleKey)
                && PDF_FORM_TEMPLATE_TYPE.equals(template.getTemplateType())) {
            items = groupItemsForPdf(items);
        }
        if ("COORD".equals(template.getTemplateType())) {
            items = appendLengthToSpec(items);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("templateName", template.getTemplateName());
        result.put("templateHtml", renderTemplateHtml(template, data, items));
        result.put("templateType", template.getTemplateType() != null ? template.getTemplateType() : "COORD");
        result.put("businessNo", resolvePrintBusinessNo(data));
        result.put("recordId", recordId);
        result.put("moduleKey", moduleKey);
        result.put("data", data);
        result.put("items", items);
        return result;
    }

    private void assertExpectedKind(PrintTemplate template, PrintOutput.Kind expectedKind) {
        if (expectedKind == null) {
            return;
        }
        boolean pdfTemplate = PDF_FORM_TEMPLATE_TYPE.equals(template.getTemplateType());
        if (expectedKind == PrintOutput.Kind.LODOP_SCRIPT && pdfTemplate) {
            throw new BusinessException(ErrorCode.NOT_ACCEPTABLE,
                    "该模板为 PDF 表单，请请求 POST " + ApiVersion.PREFIX + "/print-export-files");
        }
        if (expectedKind == PrintOutput.Kind.PDF && !pdfTemplate) {
            throw new BusinessException(ErrorCode.NOT_ACCEPTABLE,
                    "该模板为套打脚本，请请求 POST " + ApiVersion.PREFIX + "/print-exports");
        }
    }

    private List<Map<String, Object>> loadChargeItemsSafely(String moduleKey, Long recordId) {
        try {
            return chargeRowPreparer.loadChargeItems(moduleKey, recordId);
        } catch (RuntimeException ex) {
            log.warn("打印附加费用预加载失败, moduleKey={}, recordId={}", moduleKey, recordId, ex);
            return null;
        }
    }

    private boolean shouldMergeEquivalentItems(
            String moduleKey,
            PrintRenderOptions options
    ) {
        return SALES_ORDER_MODULE.equals(moduleKey)
                && (options == null || options.mergeEquivalentItems());
    }

    List<Map<String, String>> groupItemsForPdf(List<Map<String, String>> items) {
        Map<String, List<Map<String, String>>> sourceGroups = new LinkedHashMap<>();
        for (Map<String, String> item : items) {
            String sourceId = PrintItemFormatting.normalizeText(item.get("sourceFreightBillId"));
            String sourceNo = PrintItemFormatting.normalizeText(item.get("sourceNo"));
            String key = !sourceId.isBlank()
                    ? "source-id:" + sourceId
                    : !sourceNo.isBlank() ? "source-no:" + sourceNo : "unassigned";
            sourceGroups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
        }

        List<Map<String, String>> rows = new ArrayList<>();
        boolean firstSourceGroup = true;
        for (List<Map<String, String>> groupItems : sourceGroups.values()) {
            int lineIndex = 0;
            if (!firstSourceGroup) {
                rows.add(blankGroupRow());
            }
            firstSourceGroup = false;
            rows.add(sourceGroupHeader(groupItems));
            Map<String, List<Map<String, String>>> projectGroups = new LinkedHashMap<>();
            for (Map<String, String> item : groupItems) {
                String projectName = PrintItemFormatting.normalizeText(item.get("projectName"));
                String key = !projectName.isBlank() ? "project:" + projectName : "unassigned";
                projectGroups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
            }
            for (List<Map<String, String>> projectItems : projectGroups.values()) {
                rows.add(projectGroupHeader(projectItems));
                for (Map<String, String> item : projectItems) {
                    item.put("index", String.valueOf(++lineIndex));
                    rows.add(item);
                }
            }
        }
        return rows;
    }

    private Map<String, String> blankGroupRow() {
        Map<String, String> row = new LinkedHashMap<>();
        row.put("isBlankRow", "true");
        return row;
    }

    private Map<String, String> sourceGroupHeader(List<Map<String, String>> groupItems) {
        BigDecimal totalWeight = PrintItemFormatting.sumDecimal(groupItems, "weightTon");
        BigDecimal totalFreight = PrintItemFormatting.firstPositiveDecimal(groupItems, "amount");
        BigDecimal unitPrice = totalWeight.signum() > 0
                ? totalFreight.divide(
                        totalWeight,
                        PrecisionConstants.AMOUNT_SCALE,
                        PrecisionConstants.DEFAULT_ROUNDING
                )
                : BigDecimal.ZERO;
        Map<String, String> header = new LinkedHashMap<>();
        header.put("isGroupHeader", GROUP_HEADER_SOURCE);
        header.put("sourceNo", distinctText(groupItems, "sourceNo"));
        // 日期优先取明细上落库的来源物流单快照（st_freight_statement_item.source_freight_bill_time），
        // 兼容旧数据/旧调用方仍只带 billTime 的场景；模板变量名仍是 billTime。
        String sourceFreightBillTime = distinctText(groupItems, "sourceFreightBillTime");
        header.put("billTime", sourceFreightBillTime.isBlank()
                ? distinctText(groupItems, "billTime")
                : sourceFreightBillTime);
        header.put("vehiclePlate", distinctText(groupItems, "vehiclePlate"));
        header.put("totalQuantity", String.valueOf(PrintItemFormatting.sumInteger(groupItems, "quantity")));
        header.put("totalWeightTon", PrintItemFormatting.plainNumber(totalWeight));
        header.put("totalFreight", PrintItemFormatting.plainAmount(totalFreight));
        header.put("unitPrice", PrintItemFormatting.plainAmount(unitPrice));
        return header;
    }

    private Map<String, String> projectGroupHeader(List<Map<String, String>> projectItems) {
        Map<String, String> header = new LinkedHashMap<>();
        header.put("isGroupHeader", GROUP_HEADER_PROJECT);
        // 单号上提到「客户 / 项目」这一行：明细里不再重复打印同一张物流单号，列宽让给品牌/规格/仓库。
        header.put("sourceNo", distinctText(projectItems, "sourceNo"));
        header.put("customerName", distinctText(projectItems, "customerName"));
        header.put("projectName", distinctText(projectItems, "projectName"));
        header.put("totalQuantity", String.valueOf(PrintItemFormatting.sumInteger(projectItems, "quantity")));
        header.put("totalWeightTon", PrintItemFormatting.plainNumber(PrintItemFormatting.sumDecimal(projectItems, "weightTon")));
        return header;
    }

    private String distinctText(List<Map<String, String>> items, String key) {
        return items.stream()
                .map(item -> PrintItemFormatting.normalizeText(item.get(key)))
                .filter(value -> !value.isBlank())
                .distinct()
                .collect(java.util.stream.Collectors.joining("、"));
    }

    private List<Map<String, String>> appendLengthToSpec(List<Map<String, String>> items) {
        if (items.isEmpty()) {
            return items;
        }
        BiFunction<String, String, String> snapshot = specLengthResolver.snapshotResolver();
        BiFunction<String, String, String> resolver = snapshot != null ? snapshot : specLengthResolver::apply;
        return items.stream().map(item -> {
            Map<String, String> printableItem = new HashMap<>(item);
            printableItem.put("spec", resolver.apply(
                    PrintItemFormatting.normalizeText(printableItem.get("spec")),
                    PrintItemFormatting.normalizeText(printableItem.get("length"))));
            return printableItem;
        }).toList();
    }

    private void assertTemplateMatchesSettlementCompany(PrintTemplate template, Map<String, String> data) {
        if (matchesSettlementCompany(template, data)) {
            return;
        }
        throw new BusinessException(ErrorCode.VALIDATION_ERROR, "打印模板与当前结算主体不匹配");
    }

    private boolean matchesSettlementCompany(PrintTemplate template, Map<String, String> data) {
        String recordCompanyId = PrintItemFormatting.normalizeText(data.get("settlementCompanyId"));
        String recordCompanyName = PrintItemFormatting.normalizeText(data.get("settlementCompanyName"));
        String templateCompanyId = template.getSettlementCompanyId() == null
                ? ""
                : String.valueOf(template.getSettlementCompanyId());
        String templateCompanyName = PrintItemFormatting.normalizeText(template.getSettlementCompanyName());

        if (!templateCompanyId.isBlank()) {
            if (!recordCompanyId.isBlank()) {
                return templateCompanyId.equals(recordCompanyId);
            }
            return !templateCompanyName.isBlank() && templateCompanyName.equals(recordCompanyName);
        }
        if (!templateCompanyName.isBlank()) {
            return templateCompanyName.equals(recordCompanyName);
        }
        // 模板未绑定结算主体时为通用模板，适用于任何主体的单据（兜底）。
        return true;
    }

    @Transactional(readOnly = true)
    public List<PrintRecordItem> listPrintItems(String moduleKey, List<Long> recordIds) {
        // 预览入口同样只校验全局 print-previews:read; 这里补被预览模块的读取权限。
        recordAuthorization.requireReadable(moduleKey);
        dataProvider.requireSupported(moduleKey);
        if (recordIds == null || recordIds.isEmpty()) {
            return List.of();
        }
        dataProvider.assertRecordsExist(moduleKey, recordIds);
        return dataProvider.listPrintItems(moduleKey, recordIds);
    }

    /**
     * 打印明细分页查询：调用方需提供有上界的 recordIds 集合，服务端在内存中稳定分页，
     * 避免一次返回无边界的大列表。
     */
    @Transactional(readOnly = true)
    public Page<PrintRecordItem> pagePrintItems(String moduleKey, List<Long> recordIds, PageQuery query) {
        List<PrintRecordItem> all = listPrintItems(moduleKey, recordIds);
        List<PrintRecordItem> sorted = PrintItemSorting.sort(all, query);
        int from = (int) Math.min((long) query.page() * query.size(), sorted.size());
        int to = (int) Math.min((long) from + query.size(), sorted.size());
        List<PrintRecordItem> content = sorted.subList(from, to);
        return new PageImpl<>(content, PageRequest.of(query.page(), query.size()), sorted.size());
    }

    private void applyPrintOptions(Map<String, String> data, List<Map<String, String>> items, PrintRenderOptions options) {
        if (options == null) {
            return;
        }
        if (options.hideUnitPrice()) {
            data.put("unitPrice", "");
            for (Map<String, String> item : items) {
                item.put("unitPrice", "");
            }
        }
        if (options.hideRemark()) {
            data.put("remark", "");
        }
        if (options.brandOverride() != null && !options.brandOverride().isBlank()) {
            String brandOverride = options.brandOverride().trim();
            for (Map<String, String> item : items) {
                item.put("brand", brandOverride);
            }
        }
        if (options.brandOverridesByItemId() != null && !options.brandOverridesByItemId().isEmpty()) {
            for (Map<String, String> item : items) {
                String itemId = item.get("id");
                if (itemId == null || itemId.isBlank()) {
                    continue;
                }
                String override = options.brandOverridesByItemId().get(itemId);
                if (override != null && !override.isBlank()) {
                    item.put("brand", override.trim());
                }
            }
        }
        if (options.brandOverrides() == null || options.brandOverrides().isEmpty()) {
            return;
        }
        for (Map<String, String> item : items) {
            String originalBrand = item.get("brand");
            if (originalBrand == null || originalBrand.isBlank()) {
                continue;
            }
            String override = options.brandOverrides().get(originalBrand);
            if (override != null && !override.isBlank()) {
                item.put("brand", override.trim());
            }
        }
    }

    private List<Map<String, String>> applyItemOrder(List<Map<String, String>> items, PrintRenderOptions options) {
        if (options == null || options.itemOrder() == null || options.itemOrder().isEmpty() || items.isEmpty()) {
            return items;
        }
        Map<String, Map<String, String>> itemsById = new LinkedHashMap<>();
        for (Map<String, String> item : items) {
            String itemId = item.get("id");
            if (itemId != null && !itemId.isBlank()) {
                itemsById.putIfAbsent(itemId, item);
            }
        }
        if (itemsById.isEmpty()) {
            return items;
        }

        Set<String> selectedIds = new HashSet<>();
        List<Map<String, String>> orderedItems = new ArrayList<>();
        for (String itemId : options.itemOrder()) {
            Map<String, String> item = itemsById.get(itemId);
            if (item != null && selectedIds.add(itemId)) {
                orderedItems.add(item);
            }
        }
        for (Map<String, String> item : items) {
            String itemId = item.get("id");
            if (itemId == null || itemId.isBlank() || selectedIds.add(itemId)) {
                orderedItems.add(item);
            }
        }
        return orderedItems;
    }

    private List<Map<String, String>> applyItemSelection(List<Map<String, String>> items, PrintRenderOptions options) {
        if (options == null || options.selectedItemIds() == null || items.isEmpty()) {
            return items;
        }
        Set<String> selectedItemIds = new HashSet<>(options.selectedItemIds());
        return items.stream()
                .filter(item -> selectedItemIds.contains(item.get("id")))
                .toList();
    }

    private String renderTemplateHtml(PrintTemplate template, Map<String, String> data, List<Map<String, String>> items) {
        String templateHtml = template.getTemplateHtml();
        if ("COORD".equals(template.getTemplateType()) && layoutLodopRenderer.supports(templateHtml)) {
            return layoutLodopRenderer.render(template.getTemplateName(), templateHtml, data, items);
        }
        return templateHtml;
    }

    private String resolvePrintBusinessNo(Map<String, String> data) {
        return firstPresent(data, runtimeProperties.childTextValues(
                runtimeProperties.topLevelFields().path("businessNoKeys")
        ));
    }

    private String firstPresent(Map<String, String> data, List<String> keys) {
        for (String key : keys) {
            String value = data.get(key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    /** 模板 ID 解析：非正整数入参返回 422 语义校验错误，而非 NumberFormatException 500。 */
    private Long parseTemplateId(String templateId) {
        if (templateId == null || !templateId.matches("[1-9]\\d{0,18}")) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "打印模板 ID 格式不合法");
        }
        return Long.parseLong(templateId);
    }
}
