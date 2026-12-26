package com.leo.erp.sales.order.service;

import com.leo.erp.system.printtemplate.api.PrintItemOptions;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public record SalesOrderPrintXlsxOptions(
        boolean hideUnitPrice,
        boolean hideRemark,
        String brandOverride,
        Map<String, String> brandOverrides,
        Map<String, String> brandOverridesByItemId,
        List<String> itemOrder,
        List<String> selectedItemIds,
        Integer splitPieceCount,
        List<String> splitItemIds,
        Map<String, Integer> itemQuantitiesByItemId
) {

    public SalesOrderPrintXlsxOptions {
        PrintItemOptions itemOptions = new PrintItemOptions(
                brandOverride,
                brandOverrides,
                brandOverridesByItemId,
                itemOrder
        );
        brandOverride = itemOptions.brandOverride();
        brandOverrides = itemOptions.brandOverrides();
        brandOverridesByItemId = itemOptions.brandOverridesByItemId();
        itemOrder = itemOptions.itemOrder();
        selectedItemIds = normalizeSelectedItemIds(selectedItemIds);
        splitPieceCount = normalizeSplitPieceCount(splitPieceCount);
        splitItemIds = normalizeSplitItemIds(splitItemIds);
        itemQuantitiesByItemId = normalizeItemQuantitiesByItemId(itemQuantitiesByItemId);
    }

    public SalesOrderPrintXlsxOptions(
            boolean hideUnitPrice,
            boolean hideRemark,
            String brandOverride,
            Map<String, String> brandOverrides,
            Map<String, String> brandOverridesByItemId,
            List<String> itemOrder,
            List<String> selectedItemIds,
            Integer splitPieceCount,
            List<String> splitItemIds
    ) {
        this(
                hideUnitPrice,
                hideRemark,
                brandOverride,
                brandOverrides,
                brandOverridesByItemId,
                itemOrder,
                selectedItemIds,
                splitPieceCount,
                splitItemIds,
                Map.of()
        );
    }

    public static SalesOrderPrintXlsxOptions defaults() {
        return new SalesOrderPrintXlsxOptions(false, false, "", Map.of(), Map.of(), List.of(), null, null, null, Map.of());
    }

    public PrintItemOptions itemOptions() {
        return new PrintItemOptions(brandOverride, brandOverrides, brandOverridesByItemId, itemOrder);
    }

    private static List<String> normalizeSelectedItemIds(List<String> values) {
        if (values == null) {
            return null;
        }
        return values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
    }

    /**
     * {@code splitItemIds} 为 {@code null} 表示兼容旧语义（拆分所有明细）；
     * 非空集合表示仅拆分列出的明细行，空集合表示没有任何行需要拆分。
     */
    private static List<String> normalizeSplitItemIds(List<String> values) {
        if (values == null) {
            return null;
        }
        return values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
    }

    private static Integer normalizeSplitPieceCount(Integer value) {
        return value == null || value < 1 ? null : value;
    }

    private static Map<String, Integer> normalizeItemQuantitiesByItemId(Map<String, Integer> values) {
        if (values == null || values.isEmpty()) {
            return Map.of();
        }
        Map<String, Integer> normalized = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            if (key == null || value == null || value < 1) {
                return;
            }
            String trimmedKey = key.trim();
            if (!trimmedKey.isBlank()) {
                normalized.put(trimmedKey, value);
            }
        });
        return normalized.isEmpty() ? Map.of() : Collections.unmodifiableMap(normalized);
    }
}
