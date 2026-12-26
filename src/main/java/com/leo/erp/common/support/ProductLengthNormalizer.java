package com.leo.erp.common.support;

import java.util.List;

/**
 * 商品定尺与品类的统一规范化口径（单一口径实现，供主数据与行情/报价单复用）。
 *
 * <p>盘螺为卷材、无定尺概念：历史数据中可能以 {@code NULL} 或空串 {@code ""} 存储，
 * 而报单比价/供应商报价表网格均以 {@code "-"} 表达无定尺。这里把盘螺的空长度统一归一为
 * {@code "-"}，并提供查询扩展 {@link #queryLengthsFor} 以兼容库里尚未清洗的空串历史行。</p>
 */
public final class ProductLengthNormalizer {

    /** 卷材品类：无定尺概念，空长度统一归一为 {@link #NO_LENGTH}。 */
    public static final String COIL_CATEGORY = "盘螺";

    /** 无定尺的标准占位符。 */
    public static final String NO_LENGTH = "-";

    private static final String REBAR_ALIAS = "直条";
    private static final String REBAR_CANONICAL = "螺纹钢";

    private ProductLengthNormalizer() {
    }

    /** 是否为盘螺品类（trim 后精确匹配）。 */
    public static boolean isCoilCategory(String category) {
        return category != null && COIL_CATEGORY.equals(category.trim());
    }

    /**
     * 规范化类别名称（用于跨表匹配：如「直条」与「螺纹钢」视为同一螺纹钢品类）。
     *
     * <p>存储层仍保持用户录入的展示名称，仅在比价/白名单/僵尸报价匹配时走本方法归一。</p>
     */
    public static String canonicalCategory(String category) {
        if (category == null) {
            return "";
        }
        String trimmed = category.trim();
        return REBAR_ALIAS.equals(trimmed) ? REBAR_CANONICAL : trimmed;
    }

    /**
     * 规范化定尺字符串（适用于 {@code length NOT NULL} 的报价条目与基价规则表）。
     *
     * <p>盘螺的 {@code null}/空白一律归一为 {@code "-"}；其余品类 trim 后空值返回 {@code ""}。</p>
     */
    public static String normalizeForCategory(String category, String length) {
        String trimmed = length == null ? "" : length.trim();
        if (trimmed.isEmpty() && isCoilCategory(category)) {
            return NO_LENGTH;
        }
        return trimmed;
    }

    /**
     * 规范化商品主数据（{@code md_material.length} 可空列）的定尺。
     *
     * <p>盘螺的 {@code null}/空白归一为 {@code "-"}，避免前端网格因目录缺 {@code "-"} 而锁死整列；
     * 其余品类保留原有 {@code trimToNull} 语义。</p>
     */
    public static String normalizeMaterialLength(String category, String length) {
        String trimmed = length == null ? "" : length.trim();
        if (trimmed.isEmpty()) {
            return isCoilCategory(category) ? NO_LENGTH : null;
        }
        return trimmed;
    }

    /**
     * 构造查询匹配使用的定尺候选集：盘螺无定尺时同时匹配标准 {@code "-"} 与历史空串 {@code ""}。
     */
    public static List<String> queryLengthsFor(String category, String length) {
        String canonical = normalizeForCategory(category, length);
        if (isCoilCategory(category) && NO_LENGTH.equals(canonical)) {
            return List.of(NO_LENGTH, "");
        }
        return List.of(canonical);
    }

    /**
     * 构造查询匹配使用的品类候选集：「直条」与「螺纹钢」互为别名，查询时同时命中。
     */
    public static List<String> queryCategoriesFor(String category) {
        String trimmed = category == null ? "" : category.trim();
        if (REBAR_ALIAS.equals(trimmed) || REBAR_CANONICAL.equals(trimmed)) {
            return List.of(REBAR_ALIAS, REBAR_CANONICAL);
        }
        return List.of(trimmed);
    }
}
