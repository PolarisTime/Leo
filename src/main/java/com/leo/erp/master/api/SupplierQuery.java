package com.leo.erp.master.api;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public interface SupplierQuery {

    Optional<SupplierSnapshot> findActiveById(Long id);

    /**
     * 按 id 查询「未删除且状态为正常」的供应商。
     * <p>与 {@link #findActiveById(Long)} 的区别: 后者沿用其它主数据查询服务「未删除即 active」的语义,
     * 不检查启用状态; 本方法用于必须拒绝已停用供应商的场景(如报价单现货价来源)。</p>
     */
    Optional<SupplierSnapshot> findActiveNormalById(Long id);

    /**
     * 按 id 批量查询「未删除且状态为正常」的供应商，用于批量取价等需要避免 N+1 的场景。
     *
     * <p>空集合或全 null 返回空 Map；已停用、已软删或不存在的供应商不会出现在结果中。</p>
     */
    default Map<Long, SupplierSnapshot> findActiveNormalByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, SupplierSnapshot> result = new LinkedHashMap<>();
        for (Long id : ids) {
            if (id == null || result.containsKey(id)) {
                continue;
            }
            findActiveNormalById(id).ifPresent(snapshot -> result.put(id, snapshot));
        }
        return result.isEmpty() ? Map.of() : result;
    }

    /**
     * 按供应商 id 批量查询当前经营品牌与品牌规格白名单（用于最低价查询过滤僵尸报价，避免 N+1）。
     *
     * <p>返回 Map 为每个输入 id 映射一条 {@link SupplierQuoteScope}：
     * {@code activeBrands} 为该供应商当前未删除的经营品牌集合；{@code brandSpecWhitelists}
     * 仅包含配置了规格白名单的品牌（缺键或空集表示该品牌未配置白名单，回落商品资料全量规格）。</p>
     */
    default Map<Long, SupplierQuoteScope> findQuoteScopesByIds(Collection<Long> ids) {
        return Map.of();
    }

    Optional<SupplierSnapshot> findActiveByCode(String supplierCode);

    Optional<SupplierSnapshot> findFirstActiveByNameOrderByCode(String supplierName);

    List<SupplierSnapshot> findActiveByNameOrderByCode(String supplierName);

    /** 供应商品牌规格白名单键（品类与盘螺定尺已归一）。 */
    record BrandSpecKey(String category, String material, Integer spec, String length) {
    }

    /** 供应商报价准入范围：经营品牌集合 + 按品牌划分的规格白名单（未配置白名单的品牌不在 map 中）。 */
    record SupplierQuoteScope(
            Set<String> activeBrands,
            Map<String, Set<BrandSpecKey>> brandSpecWhitelists) {

        public SupplierQuoteScope {
            activeBrands = activeBrands == null ? Set.of() : Set.copyOf(activeBrands);
            if (brandSpecWhitelists == null || brandSpecWhitelists.isEmpty()) {
                brandSpecWhitelists = Map.of();
            } else {
                Map<String, Set<BrandSpecKey>> copy = new LinkedHashMap<>();
                brandSpecWhitelists.forEach((brand, specs) ->
                        copy.put(brand, specs == null ? Set.of() : Set.copyOf(specs)));
                brandSpecWhitelists = Map.copyOf(copy);
            }
        }
    }

    record SupplierSnapshot(Long id, String code, String name, String shortName) {

        /** 兼容无简称的构造(简称缺省为 null)。 */
        public SupplierSnapshot(Long id, String code, String name) {
            this(id, code, name, null);
        }

        /** 展示名: 优先简称, 否则全称。 */
        public String displayName() {
            return shortName == null || shortName.isBlank() ? name : shortName;
        }
    }
}
