package com.leo.erp.system.printtemplate.service;

import com.leo.erp.system.printtemplate.api.PrintItemOptions;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public record PrintRenderOptions(
        boolean hideUnitPrice,
        boolean hideRemark,
        boolean mergeEquivalentItems,
        String brandOverride,
        Map<String, String> brandOverrides,
        Map<String, String> brandOverridesByItemId,
        List<String> itemOrder,
        List<String> selectedItemIds,
        Integer splitPieceCount,
        List<String> splitItemIds,
        Map<String, Integer> itemQuantitiesByItemId
) {

    public PrintRenderOptions {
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

    public PrintRenderOptions(
            boolean hideUnitPrice,
            boolean hideRemark,
            boolean mergeEquivalentItems,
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
                mergeEquivalentItems,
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

    public static PrintRenderOptions defaults() {
        return new PrintRenderOptions(false, false, true, "", Map.of(), Map.of(), List.of(), null, null, null, Map.of());
    }

    public static PrintRenderOptions from(Object rawOptions) {
        if (rawOptions instanceof PrintRenderOptions options) {
            return options;
        }
        if (!(rawOptions instanceof Map<?, ?> options)) {
            return defaults();
        }
        PrintItemOptions itemOptions = PrintItemOptions.from(rawOptions);
        return new PrintRenderOptions(
                Boolean.TRUE.equals(options.get("hideUnitPrice")),
                Boolean.TRUE.equals(options.get("hideRemark")),
                !Boolean.FALSE.equals(options.get("mergeEquivalentItems")),
                itemOptions.brandOverride(),
                itemOptions.brandOverrides(),
                itemOptions.brandOverridesByItemId(),
                itemOptions.itemOrder(),
                options.containsKey("selectedItemIds") ? rawSelectedItemIds(options.get("selectedItemIds")) : null,
                rawPositiveInteger(options.get("splitPieceCount")),
                options.containsKey("splitItemIds") ? rawSelectedItemIds(options.get("splitItemIds")) : null,
                rawItemQuantitiesByItemId(options.get("itemQuantitiesByItemId"))
        );
    }

    public PrintItemOptions itemOptions() {
        return new PrintItemOptions(brandOverride, brandOverrides, brandOverridesByItemId, itemOrder);
    }

    private static List<String> rawSelectedItemIds(Object rawValue) {
        if (!(rawValue instanceof List<?> values)) {
            return List.of();
        }
        return values.stream().filter(Objects::nonNull).map(String::valueOf).toList();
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

    private static Map<String, Integer> rawItemQuantitiesByItemId(Object rawValue) {
        if (!(rawValue instanceof Map<?, ?> entries) || entries.isEmpty()) {
            return Map.of();
        }
        Map<String, Integer> parsed = new LinkedHashMap<>();
        entries.forEach((key, value) -> {
            if (key == null) {
                return;
            }
            Integer quantity = rawPositiveInteger(value);
            if (quantity != null) {
                parsed.put(String.valueOf(key), quantity);
            }
        });
        return parsed;
    }

    /** 兼容 JSON 数字与字符串形式，非法或 &lt;1 一律忽略（null）。 */
    private static Integer rawPositiveInteger(Object rawValue) {
        if (rawValue == null) {
            return null;
        }
        String text = String.valueOf(rawValue).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return normalizeSplitPieceCount(new BigDecimal(text).intValueExact());
        } catch (ArithmeticException | NumberFormatException ignored) {
            return null;
        }
    }
}
