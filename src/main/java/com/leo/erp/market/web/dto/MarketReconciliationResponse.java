package com.leo.erp.market.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

/**
 * 网价差异对账响应：汇总最新网价与系统主数据的匹配覆盖情况、未命中商品、网价新出现的名称及双侧下拉候选。
 */
@Schema(description = "网价差异对账响应")
public record MarketReconciliationResponse(
        @Schema(description = "对账取价日期")
        LocalDate quoteDate,
        @Schema(description = "对账取价时段")
        String period,
        @Schema(description = "数据源")
        String source,
        @Schema(description = "市场")
        String market,
        @Schema(description = "最新网价总条数")
        int totalQuotes,
        @Schema(description = "启用实体商品总数")
        int totalMaterials,
        @Schema(description = "已命中网价商品数")
        int matchedMaterials,
        @Schema(description = "未命中网价商品数")
        int unmatchedMaterials,
        @Schema(description = "网价侧可选值（供值映射目标写法下拉点选）")
        QuoteSideOptions quoteOptions,
        @Schema(description = "系统主数据可选值（供值映射源写法下拉点选）")
        SystemSideOptions systemOptions,
        @Schema(description = "网价中出现但系统无同名主数据且无映射规则的新名称")
        List<UnmatchedQuoteValue> unmatchedQuoteValues,
        @Schema(description = "最新网价未命中的启用商品列表")
        List<UnmatchedMaterialItem> unmatchedMaterialItems) {

    public record QuoteSideOptions(
            List<String> factories,
            List<String> breeds,
            List<String> materials,
            List<String> specs) {
    }

    public record SystemSideOptions(
            List<String> brands,
            List<String> categories,
            List<String> materials,
            List<String> lengths) {
    }

    public record UnmatchedQuoteValue(
            @Schema(description = "建议映射维度: BRAND / CATEGORY / MATERIAL")
            String dimension,
            @Schema(description = "网价中的原始名称")
            String quoteValue,
            @Schema(description = "在最新网价中出现的条数")
            int quoteCount,
            @Schema(description = "样例钢厂")
            String sampleFactory,
            @Schema(description = "样例品名")
            String sampleBreed,
            @Schema(description = "样例材质")
            String sampleMaterial,
            @Schema(description = "样例规格")
            String sampleSpec) {
    }

    public record UnmatchedMaterialItem(
            String materialCode,
            String brand,
            String category,
            String material,
            String spec,
            String length,
            @Schema(description = "未命中原因提示")
            String reason) {
    }
}
