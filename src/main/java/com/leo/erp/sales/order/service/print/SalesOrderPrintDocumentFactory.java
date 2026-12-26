package com.leo.erp.sales.order.service.print;

import com.leo.erp.common.support.PrecisionConstants;
import com.leo.erp.sales.order.domain.entity.SalesOrder;
import com.leo.erp.sales.order.domain.entity.SalesOrderItem;
import com.leo.erp.sales.order.service.SalesOrderPrintXlsxOptions;
import com.leo.erp.system.printtemplate.api.PrintItemOptions;
import com.leo.erp.system.printtemplate.api.PrintItemSplitter;
import com.leo.erp.system.printtemplate.api.PrintSpecLengthQuery;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class SalesOrderPrintDocumentFactory {

    /** 规格后缀来自定尺主数据（见 PrintSpecLengthQuery），不再写死 12米。 */
    private final PrintSpecLengthQuery specLengthResolver;

    public SalesOrderPrintDocumentFactory(PrintSpecLengthQuery specLengthResolver) {
        this.specLengthResolver = specLengthResolver;
    }

    public SalesOrderPrintDocument create(SalesOrder order, SalesOrderPrintXlsxOptions options, int rowsPerPage) {
        SalesOrderPrintXlsxOptions safeOptions = options == null ? SalesOrderPrintXlsxOptions.defaults() : options;
        List<SalesOrderItem> items = order.getItems().stream()
                .sorted(Comparator.comparing(SalesOrderItem::getLineNo, Comparator.nullsLast(Integer::compareTo)))
                .toList();
        items = applyItemSelection(items, safeOptions.selectedItemIds());
        items = applyItemOrder(items, safeOptions.itemOptions());
        List<SalesOrderPrintLine> lines = items.stream()
                .map(item -> toLine(item, safeOptions))
                .toList();
        lines = splitLines(lines, safeOptions.splitPieceCount(), safeOptions.splitItemIds());

        return new SalesOrderPrintDocument(
                order.getOrderNo(),
                order.getSettlementCompanyName(),
                order.getCustomerName(),
                order.getProjectName(),
                safeOptions.hideRemark() ? "" : order.getRemark(),
                order.getDeliveryDate(),
                pages(lines, rowsPerPage)
        );
    }

    private SalesOrderPrintLine toLine(SalesOrderItem item, SalesOrderPrintXlsxOptions options) {
        String itemId = item.getId() == null ? "" : String.valueOf(item.getId());
        Integer quantity = item.getQuantity();
        BigDecimal weightTon = item.getWeightTon();
        Integer overrideQty = options.itemQuantitiesByItemId().get(itemId);
        if (overrideQty != null && overrideQty >= 1 && quantity != null && overrideQty < quantity) {
            weightTon = PrintItemSplitter.scaleDecimal(
                    weightTon,
                    BigDecimal.valueOf(overrideQty),
                    BigDecimal.valueOf(quantity),
                    PrecisionConstants.WEIGHT_SCALE
            );
            quantity = overrideQty;
        }
        return new SalesOrderPrintLine(
                itemId,
                brand(item, options.itemOptions()),
                item.getCategory(),
                item.getMaterial(),
                specLengthResolver.apply(item.getSpec(), item.getLength()),
                quantity,
                item.getPieceWeightTon(),
                weightTon,
                options.hideUnitPrice() ? null : item.getUnitPrice()
        );
    }

    private List<SalesOrderPrintLine> splitLines(List<SalesOrderPrintLine> lines,
                                                 Integer splitPieceCount,
                                                 List<String> splitItemIds) {
        if (splitPieceCount == null || splitPieceCount < 1 || lines.isEmpty()) {
            return lines;
        }
        Set<String> selectedItemIds = splitItemIds == null ? null : new HashSet<>(splitItemIds);
        List<SalesOrderPrintLine> result = new ArrayList<>(lines.size());
        for (SalesOrderPrintLine line : lines) {
            if (selectedItemIds != null && !selectedItemIds.contains(line.id())) {
                result.add(line);
                continue;
            }
            BigDecimal quantity = line.quantity() == null ? null : BigDecimal.valueOf(line.quantity());
            List<PrintItemSplitter.Part> parts = PrintItemSplitter.split(
                    quantity,
                    line.weightTon(),
                    null,
                    splitPieceCount
            );
            if (parts == null) {
                result.add(line);
                continue;
            }
            for (PrintItemSplitter.Part part : parts) {
                result.add(new SalesOrderPrintLine(
                        line.id(),
                        line.brand(),
                        line.category(),
                        line.material(),
                        line.spec(),
                        part.quantity().intValueExact(),
                        line.pieceWeightTon(),
                        part.weight(),
                        line.unitPrice()
                ));
            }
        }
        return result;
    }

    private List<SalesOrderPrintPage> pages(List<SalesOrderPrintLine> lines, int rowsPerPage) {
        int safeRowsPerPage = Math.max(1, rowsPerPage);
        int pageCount = Math.max(1, (int) Math.ceil(lines.size() / (double) safeRowsPerPage));
        List<SalesOrderPrintPage> pages = new ArrayList<>();
        for (int pageIndex = 0; pageIndex < pageCount; pageIndex += 1) {
            int start = pageIndex * safeRowsPerPage;
            int end = Math.min(lines.size(), start + safeRowsPerPage);
            List<SalesOrderPrintLine> pageLines = lines.subList(start, end);
            pages.add(new SalesOrderPrintPage(
                    pageIndex + 1,
                    pageLines,
                    totalQuantity(pageLines),
                    totalWeight(pageLines)
            ));
        }
        return pages;
    }

    private List<SalesOrderItem> applyItemOrder(List<SalesOrderItem> items, PrintItemOptions options) {
        if (options == null || options.itemOrder().isEmpty() || items.isEmpty()) {
            return items;
        }
        Map<String, SalesOrderItem> itemsById = new LinkedHashMap<>();
        for (SalesOrderItem item : items) {
            if (item.getId() != null) {
                itemsById.putIfAbsent(String.valueOf(item.getId()), item);
            }
        }
        if (itemsById.isEmpty()) {
            return items;
        }

        Set<String> selectedIds = new HashSet<>();
        List<SalesOrderItem> orderedItems = new ArrayList<>();
        for (String itemId : options.itemOrder()) {
            SalesOrderItem item = itemsById.get(itemId);
            if (item != null && selectedIds.add(itemId)) {
                orderedItems.add(item);
            }
        }
        for (SalesOrderItem item : items) {
            String itemId = item.getId() == null ? "" : String.valueOf(item.getId());
            if (itemId.isBlank() || selectedIds.add(itemId)) {
                orderedItems.add(item);
            }
        }
        return orderedItems;
    }

    private List<SalesOrderItem> applyItemSelection(List<SalesOrderItem> items, List<String> selectedItemIds) {
        if (selectedItemIds == null || items.isEmpty()) {
            return items;
        }
        Set<String> selectedIds = new HashSet<>(selectedItemIds);
        return items.stream()
                .filter(item -> item.getId() != null && selectedIds.contains(String.valueOf(item.getId())))
                .toList();
    }

    private String brand(SalesOrderItem item, PrintItemOptions options) {
        if (options == null) {
            return item.getBrand();
        }
        if (!options.brandOverride().isBlank()) {
            return options.brandOverride();
        }
        String itemId = item.getId() == null ? "" : String.valueOf(item.getId());
        String itemOverride = options.brandOverridesByItemId().get(itemId);
        if (itemOverride != null && !itemOverride.isBlank()) {
            return itemOverride;
        }
        String brand = item.getBrand();
        String brandOverride = brand == null ? null : options.brandOverrides().get(brand);
        return brandOverride == null || brandOverride.isBlank() ? brand : brandOverride;
    }

    private BigDecimal totalWeight(List<SalesOrderPrintLine> lines) {
        return lines.stream()
                .map(SalesOrderPrintLine::weightTon)
                .filter(value -> value != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private int totalQuantity(List<SalesOrderPrintLine> lines) {
        return lines.stream()
                .map(SalesOrderPrintLine::quantity)
                .filter(value -> value != null)
                .reduce(0, Integer::sum);
    }
}
