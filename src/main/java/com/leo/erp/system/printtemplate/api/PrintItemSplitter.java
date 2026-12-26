package com.leo.erp.system.printtemplate.api;

import com.leo.erp.common.support.PrecisionConstants;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 打印明细「按每份件数拆分」工具。
 *
 * <p>当 {@code splitPieceCount = N}（N ≥ 1）且明细数量大于 N 时，把一条明细拆成多行：
 * 每行 N 件，无法整除的余数并入最后一行（例：数量 100、N=25 → 25/25/25/25；
 * 数量 103、N=25 → 25/25/25/28）。</p>
 *
 * <p>拆分范围由「逐行勾选」的明细 ID 集合决定：集合为 {@code null} 时兼容旧语义拆分所有明细，
 * 非空集合仅拆分列出的行，空集合不拆分任何行；合并产生的行由
 * {@code PrintRecordItemMerger} 写入 {@link #SPLIT_REQUEST_FIELD} 标记后同样参与拆分。</p>
 *
 * <p>重量与金额按「该份数量 / 原数量」比例缩放。为保证拆分后各份之和与原值一致，
 * 采用累计舍入法：第 i 份 = round(原值 × 累计数量_i / 原数量) − round(原值 × 累计数量_{i-1} / 原数量)。
 * 相邻项相消后，各份之和恰好等于 round(原值)。</p>
 */
public final class PrintItemSplitter {

    static final String QUANTITY_FIELD = "quantity";
    static final String WEIGHT_FIELD = "weightTon";
    static final String AMOUNT_FIELD = "amount";
    static final String SPLIT_INDEX_FIELD = "_splitIndex";
    static final String SPLIT_TOTAL_FIELD = "_splitTotal";
    /** 逐行拆分标记：合并行在该字段为 {@code "true"} 时参与拆分；属于打印明细的跨模块契约字段。 */
    public static final String SPLIT_REQUEST_FIELD = "_splitRequested";

    private static final int WEIGHT_SCALE = PrecisionConstants.WEIGHT_SCALE;
    private static final int AMOUNT_SCALE = PrecisionConstants.AMOUNT_SCALE;

    private PrintItemSplitter() {
    }

    /**
     * 拆分 Map 形式的打印明细。未开启拆分（null / &lt;1）、明细为空或单条无需拆分时原样保留。
     */
    public static List<Map<String, String>> splitItems(List<Map<String, String>> items, Integer splitPieceCount) {
        return splitItems(items, splitPieceCount, null);
    }

    /**
     * 按「逐行勾选」的明细 ID 集合拆分：{@code splitItemIds} 为 {@code null} 拆分所有明细，
     * 非空集合仅拆分列出的行（或带拆分标记的合并行），空集合不拆分任何行。
     */
    public static List<Map<String, String>> splitItems(List<Map<String, String>> items,
                                                       Integer splitPieceCount,
                                                       Collection<String> splitItemIds) {
        if (items == null || items.isEmpty()) {
            return items;
        }
        Set<String> selectedItemIds = splitItemIds == null ? null : new HashSet<>(splitItemIds);
        if (!isActive(splitPieceCount)) {
            items.forEach(PrintItemSplitter::clearSplitRequest);
            return items;
        }
        List<Map<String, String>> result = new ArrayList<>(items.size());
        boolean changed = false;
        for (Map<String, String> item : items) {
            if (!isSplitRequested(item, selectedItemIds)) {
                result.add(clearSplitRequest(item));
                continue;
            }
            List<Map<String, String>> rows = splitItem(item, splitPieceCount);
            if (rows.size() == 1 && rows.get(0) == item) {
                result.add(clearSplitRequest(item));
                continue;
            }
            changed = true;
            rows.forEach(PrintItemSplitter::clearSplitRequest);
            result.addAll(rows);
        }
        return changed ? result : items;
    }

    private static boolean isSplitRequested(Map<String, String> item, Set<String> selectedItemIds) {
        if (selectedItemIds == null) {
            return true;
        }
        return selectedItemIds.contains(item.get("id"))
                || "true".equals(item.get(SPLIT_REQUEST_FIELD));
    }

    private static Map<String, String> clearSplitRequest(Map<String, String> item) {
        item.remove(SPLIT_REQUEST_FIELD);
        return item;
    }

    /**
     * 计算拆分后的份列表。数量缺失、非正、≤ N 或拆分后只有一份时返回 {@code null}（表示不拆）。
     *
     * @param totalQuantity 原数量，必须为正数
     * @param totalWeight   原重量，为 {@code null} 时不缩放
     * @param totalAmount   原金额，为 {@code null} 时不缩放
     */
    public static List<Part> split(
            BigDecimal totalQuantity,
            BigDecimal totalWeight,
            BigDecimal totalAmount,
            Integer splitPieceCount
    ) {
        if (!isActive(splitPieceCount) || totalQuantity == null || totalQuantity.signum() <= 0) {
            return null;
        }
        BigDecimal pieceCount = BigDecimal.valueOf(splitPieceCount);
        if (totalQuantity.compareTo(pieceCount) <= 0) {
            return null;
        }

        List<BigDecimal> quantities = new ArrayList<>();
        BigDecimal remaining = totalQuantity;
        while (remaining.compareTo(pieceCount) >= 0) {
            quantities.add(pieceCount);
            remaining = remaining.subtract(pieceCount);
        }
        if (quantities.size() <= 1) {
            return null;
        }
        // 余数并入最后一行，保证各份数量之和与原数量一致
        int lastIndex = quantities.size() - 1;
        quantities.set(lastIndex, quantities.get(lastIndex).add(remaining));

        int total = quantities.size();
        List<Part> parts = new ArrayList<>(total);
        BigDecimal cumulative = BigDecimal.ZERO;
        BigDecimal previousWeight = BigDecimal.ZERO;
        BigDecimal previousAmount = BigDecimal.ZERO;
        for (int index = 0; index < total; index += 1) {
            cumulative = cumulative.add(quantities.get(index));
            BigDecimal cumulativeWeight = scaledCumulative(totalWeight, cumulative, totalQuantity, WEIGHT_SCALE);
            BigDecimal cumulativeAmount = scaledCumulative(totalAmount, cumulative, totalQuantity, AMOUNT_SCALE);
            parts.add(new Part(
                    index + 1,
                    total,
                    quantities.get(index),
                    totalWeight == null ? null : cumulativeWeight.subtract(previousWeight),
                    totalAmount == null ? null : cumulativeAmount.subtract(previousAmount)
            ));
            previousWeight = cumulativeWeight;
            previousAmount = cumulativeAmount;
        }
        return parts;
    }

    private static List<Map<String, String>> splitItem(Map<String, String> item, int splitPieceCount) {
        BigDecimal totalQuantity = decimal(item.get(QUANTITY_FIELD));
        BigDecimal totalWeight = decimal(item.get(WEIGHT_FIELD));
        BigDecimal totalAmount = decimal(item.get(AMOUNT_FIELD));
        List<Part> parts = split(totalQuantity, totalWeight, totalAmount, splitPieceCount);
        if (parts == null) {
            return List.of(item);
        }
        List<Map<String, String>> rows = new ArrayList<>(parts.size());
        for (Part part : parts) {
            Map<String, String> row = new LinkedHashMap<>(item);
            row.put(QUANTITY_FIELD, plainQuantity(part.quantity()));
            if (totalWeight != null) {
                row.put(WEIGHT_FIELD, fixed(part.weight(), WEIGHT_SCALE));
            } else {
                row.remove(WEIGHT_FIELD);
            }
            if (totalAmount != null) {
                row.put(AMOUNT_FIELD, fixed(part.amount(), AMOUNT_SCALE));
            } else {
                row.remove(AMOUNT_FIELD);
            }
            row.put(SPLIT_INDEX_FIELD, String.valueOf(part.index()));
            row.put(SPLIT_TOTAL_FIELD, String.valueOf(part.total()));
            rows.add(row);
        }
        return rows;
    }

    /**
     * 按逐行「本次打印件数」缩放明细（用于先打 5 件、后打 5 件的分批打印场景）。
     *
     * <p>仅当目标件数为 1..原数量-1 时按比例缩放重量与金额；未配置、非法或 ≥ 原数量的行原样保留。</p>
     */
    public static List<Map<String, String>> applyQuantityOverrides(
            List<Map<String, String>> items,
            Map<String, Integer> itemQuantitiesByItemId
    ) {
        if (items == null || items.isEmpty() || itemQuantitiesByItemId == null || itemQuantitiesByItemId.isEmpty()) {
            return items;
        }
        List<Map<String, String>> result = new ArrayList<>(items.size());
        boolean changed = false;
        for (Map<String, String> item : items) {
            Integer overrideQty = item == null ? null : itemQuantitiesByItemId.get(item.get("id"));
            if (overrideQty == null || overrideQty < 1) {
                result.add(item);
                continue;
            }
            BigDecimal totalQuantity = decimal(item.get(QUANTITY_FIELD));
            BigDecimal targetQuantity = BigDecimal.valueOf(overrideQty);
            if (totalQuantity == null || totalQuantity.signum() <= 0 || targetQuantity.compareTo(totalQuantity) >= 0) {
                result.add(item);
                continue;
            }
            changed = true;
            Map<String, String> scaled = new LinkedHashMap<>(item);
            scaled.put(QUANTITY_FIELD, plainQuantity(targetQuantity));
            BigDecimal totalWeight = decimal(item.get(WEIGHT_FIELD));
            if (totalWeight != null) {
                scaled.put(WEIGHT_FIELD, fixed(scaleDecimal(totalWeight, targetQuantity, totalQuantity, WEIGHT_SCALE), WEIGHT_SCALE));
            }
            BigDecimal totalAmount = decimal(item.get(AMOUNT_FIELD));
            if (totalAmount != null) {
                scaled.put(AMOUNT_FIELD, fixed(scaleDecimal(totalAmount, targetQuantity, totalQuantity, AMOUNT_SCALE), AMOUNT_SCALE));
            }
            result.add(scaled);
        }
        return changed ? result : items;
    }

    /** 按「部分数量 / 原数量」比例缩放重量或金额（唯一口径，供打印渲染与套打导出复用）。 */
    public static BigDecimal scaleDecimal(
            BigDecimal total,
            BigDecimal partQuantity,
            BigDecimal totalQuantity,
            int scale
    ) {
        if (total == null || partQuantity == null || totalQuantity == null || totalQuantity.signum() <= 0) {
            return total;
        }
        return total.multiply(partQuantity).divide(totalQuantity, scale, RoundingMode.HALF_UP);
    }

    private static boolean isActive(Integer splitPieceCount) {
        return splitPieceCount != null && splitPieceCount >= 1;
    }

    private static BigDecimal scaledCumulative(
            BigDecimal total,
            BigDecimal cumulative,
            BigDecimal totalQuantity,
            int scale
    ) {
        if (total == null) {
            return BigDecimal.ZERO;
        }
        return scaleDecimal(total, cumulative, totalQuantity, scale);
    }

    private static BigDecimal decimal(String value) {
        if (value == null || value.isBlank() || "-".equals(value.trim())) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String plainQuantity(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static String fixed(BigDecimal value, int scale) {
        return value == null ? "" : value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    /** 拆分后的一份明细：份序号从 1 开始，数量为整数。 */
    public record Part(int index, int total, BigDecimal quantity, BigDecimal weight, BigDecimal amount) {
    }
}
