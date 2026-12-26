package com.leo.erp.market.service;

import com.leo.erp.master.api.MaterialQuery;
import com.leo.erp.master.api.ValueAliasDimension;
import com.leo.erp.master.api.ValueAliasQuery;
import com.leo.erp.market.domain.entity.SteelArticle;
import com.leo.erp.market.domain.entity.SteelQuote;
import com.leo.erp.market.mysteel.MysteelProperties;
import com.leo.erp.market.lengthpremium.service.LengthPremiumService;
import com.leo.erp.market.repository.SteelArticleRepository;
import com.leo.erp.market.repository.SteelQuoteRepository;
import com.leo.erp.market.web.dto.MaterialPriceMatchResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 商品信息 ↔ 行情匹配(纯规则计算, 不落库):
 * <ul>
 *   <li>商品材质在忽略列表(如 HRB500E)中 → 无网价;</li>
 *   <li>品牌按别名映射到钢厂, 未配置别名按同名匹配, 无同名钢厂 → 无网价;</li>
 *   <li>类别映射到品名(直条→螺纹钢);</li>
 *   <li>行情规格覆盖商品规格(Φ12-14 覆盖 12/14), 精确规格优先于区间;</li>
 *   <li>备注单规格价(Φ16:3160)优先于基准价;</li>
 *   <li>长度加价(12米+30), 其余为基准价;</li>
 *   <li>无行情 → 状态"无网价"。</li>
 * </ul>
 */
@Slf4j
@Service
public class SteelQuoteMatchService {

    static final String STATUS_MATCHED = "匹配";
    static final String STATUS_NO_PRICE = "无网价";
    /** 西本无品牌: 统一以虚拟品牌「基准价」标识, 供前端识别与按规格取价。 */
    public static final String VIRTUAL_BRAND = "基准价";
    private static final String SPEC_PREFIX = "Φ";
    private static final String LENGTH_METER_SUFFIX = "米";

    private final SteelQuoteRepository quoteRepository;
    private final SteelArticleRepository articleRepository;
    private final MaterialQuery materialQuery;
    private final MysteelProperties properties;
    private final ValueAliasQuery valueAliasQuery;
    private final LengthPremiumService lengthPremiumService;

    public SteelQuoteMatchService(SteelQuoteRepository quoteRepository,
                                  SteelArticleRepository articleRepository,
                                  MaterialQuery materialQuery, MysteelProperties properties,
                                  ValueAliasQuery valueAliasQuery,
                                  LengthPremiumService lengthPremiumService) {
        this.quoteRepository = quoteRepository;
        this.articleRepository = articleRepository;
        this.materialQuery = materialQuery;
        this.properties = properties;
        this.valueAliasQuery = valueAliasQuery;
        this.lengthPremiumService = lengthPremiumService;
    }

    /**
     * 归一化查表（按条合并）：以内置默认规则为底表，再用 {@code md_value_alias} 里维护的规则逐条覆盖/追加。
     *
     * <p>为什么不能「表非空就整表放弃内置默认」：V171 仅初始化了类别映射，未把内置的 7 条品牌映射
     * （如 {@code 中杭 → 今胜中杭}、{@code 铜陵富鑫 → 安徽富鑫}、{@code 芜湖富鑫 → 安徽富鑫}）写入表内；
     * 一旦用户在「值映射」页新增任意 1 条品牌规则，旧逻辑 {@code mapping.isEmpty() ? fallback : mapping}
     * 会瞬间把全部内置品牌映射抹掉，导致所有依赖别名的品牌网价全部空白。按条合并既保留了「表内优先于内置」，
     * 又确保增量新增规则不会破坏既有默认映射。</p>
     */
    private static Map<String, String> mergeAliasMap(Map<String, String> fallback, Map<String, String> tableMapping) {
        if (tableMapping == null || tableMapping.isEmpty()) {
            return fallback;
        }
        Map<String, String> merged = new HashMap<>(fallback.size() + tableMapping.size());
        merged.putAll(fallback);
        merged.putAll(tableMapping);
        return merged;
    }

    /** 读取指定维度的表内别名映射（空或 null 统一归一为空 Map）。 */
    private Map<String, String> loadTableAliasMap(ValueAliasDimension dimension) {
        Map<String, String> mapping = valueAliasQuery.mapping(dimension);
        return mapping == null ? Map.of() : mapping;
    }

    /** 按日期+时段匹配全部实体商品(Mysteel 默认源); 未传日期/时段时取最新文章的日期与时段。 */
    @Transactional(readOnly = true)
    public List<MaterialPriceMatchResponse> match(LocalDate date, String period) {
        return match(date, period, SteelQuoteStore.SOURCE_MYSTEEL, null);
    }

    /**
     * 按数据源+地区匹配全部实体商品。
     * <ul>
     *   <li>MYSTEEL: 按品牌别名匹配, 地区固定配置市场(杭州);</li>
     *   <li>STEELX: 忽略品牌, 按 品名+规格+材质 匹配, 地区为城市中文名。</li>
     * </ul>
     */
    @Transactional(readOnly = true)
    public List<MaterialPriceMatchResponse> match(LocalDate date, String period, String source, String region) {
        boolean steelx = SteelQuoteStore.SOURCE_STEELX.equalsIgnoreCase(source);
        String effectiveSource = steelx ? SteelQuoteStore.SOURCE_STEELX : SteelQuoteStore.SOURCE_MYSTEEL;
        String market = steelx
                ? (region == null || region.isBlank() ? properties.getMarket() : region.trim())
                : properties.getMarket();

        Optional<SteelArticle> latest = date == null
                ? articleRepository.findFirstBySourceAndMarketAndDeletedFlagFalseOrderByArticleDateDescArticleTimeDesc(
                        effectiveSource, market)
                : articleRepository.findFirstBySourceAndMarketAndArticleDateAndDeletedFlagFalseOrderByArticleTimeDesc(
                        effectiveSource, market, date);
        if (latest.isEmpty()) {
            return List.of();
        }
        SteelArticle article = latest.get();
        LocalDate quoteDate = article.getArticleDate();
        String quotePeriod = (period != null && !period.isBlank()) ? period.trim() : article.getPeriod();

        List<SteelQuote> quotes = quoteRepository
                .findBySourceAndMarketAndQuoteDateAndPeriodAndDeletedFlagFalse(
                        effectiveSource, market, quoteDate, quotePeriod);
        List<MaterialQuery.MaterialSnapshot> materials = materialQuery.findActiveProducts();
        Map<String, String> effectiveBreedMap = mergeAliasMap(
                properties.getMatch().getBreedMap(), loadTableAliasMap(ValueAliasDimension.CATEGORY));
        Map<String, String> tableBrandMap = steelx ? Map.of() : loadTableAliasMap(ValueAliasDimension.BRAND);
        Map<String, String> effectiveBrandMap = steelx
                ? Map.of()
                : mergeAliasMap(properties.getMatch().getBrandAlias(), tableBrandMap);
        Map<QuoteKey, SteelQuote> indexedQuotes = steelx ? Map.of() : indexQuotes(quotes);

        List<MaterialPriceMatchResponse> rows = new ArrayList<>(materials.size());
        for (MaterialQuery.MaterialSnapshot material : materials) {
            rows.add(steelx
                    ? matchOneNonBranded(material, quoteDate, quotePeriod, quotes, effectiveBreedMap)
                    : matchOne(material, quoteDate, quotePeriod, indexedQuotes, tableBrandMap,
                            effectiveBrandMap, effectiveBreedMap));
        }
        return rows;
    }

    /**
     * 西本无品牌匹配: 品名(类别映射) + 规格覆盖 + 材质 命中即可, 品牌忽略。
     * 精确规格优先; 12 米由备注(长度)标记, 需与商品长度一致。
     */
    private MaterialPriceMatchResponse matchOneNonBranded(MaterialQuery.MaterialSnapshot material,
                                                          LocalDate quoteDate, String quotePeriod,
                                                          List<SteelQuote> quotes,
                                                          Map<String, String> effectiveBreedMap) {
        String materialName = material.material();
        if (properties.getMatch().getIgnoredMaterials().contains(materialName)) {
            return noPrice(material, quoteDate, quotePeriod);
        }
        String category = material.category();
        String breed = effectiveBreedMap.getOrDefault(category, category);
        Integer erpSpec = parseSpec(material.spec());
        if (erpSpec == null) {
            return noPrice(material, quoteDate, quotePeriod);
        }
        String erpLength = normalizeLength(material.length());
        List<SteelQuote> candidates = new ArrayList<>();
        for (SteelQuote quote : quotes) {
            if (!breed.equals(quote.getBreed()) || !materialName.equals(quote.getMaterial())
                    || !specCovers(quote.getSpec(), erpSpec)) {
                continue;
            }
            String quoteLength = normalizeLength(quote.getRemark());
            if (!java.util.Objects.equals(quoteLength, erpLength)) {
                continue;
            }
            candidates.add(quote);
        }
        if (candidates.isEmpty()) {
            return noPrice(material, quoteDate, quotePeriod);
        }
        SteelQuote selected = candidates.stream()
                .min((a, b) -> {
                    boolean exactA = isExactSpec(a.getSpec());
                    boolean exactB = isExactSpec(b.getSpec());
                    if (exactA != exactB) {
                        return exactA ? -1 : 1;
                    }
                    return a.getSpec().compareTo(b.getSpec());
                })
                .orElseThrow();
        BigDecimal price = selected.getPrice();
        return new MaterialPriceMatchResponse(material.id(), material.materialCode(), VIRTUAL_BRAND,
                materialName, category, material.spec(), material.length(), STATUS_MATCHED,
                selected.getFactory(), selected.getSpec(), false, price, price, "基准价",
                selected.getChangeVal(), selected.getRemark(), quoteDate, quotePeriod);
    }

    /** 归一化长度: 空/无米数视为 9米(螺纹钢基准), 兼容 "12米"/"12 米"/"-"。 */
    private static String normalizeLength(String length) {
        if (length == null) {
            return "9米";
        }
        String digits = length.replaceAll("[^0-9]", "");
        return digits.isEmpty() ? "9米" : digits + "米";
    }

    private MaterialPriceMatchResponse matchOne(MaterialQuery.MaterialSnapshot material, LocalDate quoteDate,
                                                String quotePeriod, Map<QuoteKey, SteelQuote> index,
                                                Map<String, String> tableBrandMap,
                                                Map<String, String> effectiveBrandMap,
                                                Map<String, String> effectiveBreedMap) {
        String materialName = material.material();
        if (properties.getMatch().getIgnoredMaterials().contains(materialName)) {
            return noPrice(material, quoteDate, quotePeriod);
        }
        String brand = material.brand();
        String alias = effectiveBrandMap.getOrDefault(brand, brand);
        // 仅当表内未对该品牌显式指定正向映射时，容错兼容「网价钢厂名 → 系统品牌简称」的反向 1:1 录入（如 今胜中杭 → 中杭）
        boolean allowReverseTableMatch = brand != null && !tableBrandMap.containsKey(brand);
        String category = material.category();
        String breed = effectiveBreedMap.getOrDefault(category, category);
        Integer erpSpec = parseSpec(material.spec());
        if (erpSpec == null) {
            return noPrice(material, quoteDate, quotePeriod);
        }
        List<SteelQuote> candidates = new ArrayList<>();
        for (SteelQuote quote : index.values()) {
            boolean factoryMatched = (alias != null && alias.equals(quote.getFactory()))
                    || (allowReverseTableMatch
                            && quote.getFactory() != null
                            && brand.equals(tableBrandMap.get(quote.getFactory())));
            if (factoryMatched && breed.equals(quote.getBreed())
                    && materialName.equals(quote.getMaterial()) && specCovers(quote.getSpec(), erpSpec)) {
                candidates.add(quote);
            }
        }
        if (candidates.isEmpty()) {
            return noPrice(material, quoteDate, quotePeriod);
        }
        // 精确规格(Φ16)优先于区间规格(Φ16-25), 同级取规格最小者
        SteelQuote selected = candidates.stream()
                .min((a, b) -> {
                    boolean exactA = isExactSpec(a.getSpec());
                    boolean exactB = isExactSpec(b.getSpec());
                    if (exactA != exactB) {
                        return exactA ? -1 : 1;
                    }
                    return a.getSpec().compareTo(b.getSpec());
                })
                .orElseThrow();

        Optional<BigDecimal> singleOverride = singleSpecPrice(selected.getRemark(), erpSpec);
        BigDecimal basePrice = singleOverride.orElseGet(selected::getPrice);
        boolean single = singleOverride.isPresent();
        BigDecimal price = applyLengthPremium(basePrice, material.length());
        String priceType = resolvePriceType(material.length(), single);
        return new MaterialPriceMatchResponse(material.id(), material.materialCode(), brand, materialName, category,
                material.spec(), material.length(), STATUS_MATCHED, selected.getFactory(), selected.getSpec(),
                single, basePrice, price, priceType, selected.getChangeVal(),
                selected.getRemark(), quoteDate, quotePeriod);
    }

    private MaterialPriceMatchResponse noPrice(MaterialQuery.MaterialSnapshot material, LocalDate quoteDate,
                                               String quotePeriod) {
        return new MaterialPriceMatchResponse(material.id(), material.materialCode(), material.brand(),
                material.material(), material.category(), material.spec(), material.length(), STATUS_NO_PRICE,
                null, null, false, null, null, null, null, null, quoteDate, quotePeriod);
    }

    private Map<QuoteKey, SteelQuote> indexQuotes(List<SteelQuote> quotes) {
        Map<QuoteKey, SteelQuote> index = new HashMap<>(quotes.size());
        for (SteelQuote quote : quotes) {
            index.put(new QuoteKey(quote.getFactory(), quote.getBreed(), quote.getMaterial(), quote.getSpec()),
                    quote);
        }
        return index;
    }

    /** 行情合并规格是否覆盖商品单规格: Φ12-14 覆盖 12/14, Φ16 仅覆盖 16。 */
    static boolean specCovers(String mysteelSpec, int erpSpec) {
        Matcher matcher = Pattern.compile(SPEC_PREFIX + "(\\d+)(?:-(\\d+))?").matcher(mysteelSpec == null ? "" : mysteelSpec);
        if (!matcher.find()) {
            return false;
        }
        int low = Integer.parseInt(matcher.group(1));
        int high = matcher.group(2) != null ? Integer.parseInt(matcher.group(2)) : low;
        return erpSpec >= low && erpSpec <= high;
    }

    private static boolean isExactSpec(String mysteelSpec) {
        return mysteelSpec != null && mysteelSpec.matches(SPEC_PREFIX + "\\d+");
    }

    /** 备注中的单规格价, 如 "Φ16:3160;货少" → 16 → 3160。 */
    static Optional<BigDecimal> singleSpecPrice(String remark, int erpSpec) {
        if (remark == null || remark.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = Pattern.compile(SPEC_PREFIX + "(\\d+):(\\d+)").matcher(remark);
        while (matcher.find()) {
            if (Integer.parseInt(matcher.group(1)) == erpSpec) {
                return Optional.of(new BigDecimal(matcher.group(2)));
            }
        }
        return Optional.empty();
    }

    /** 长度加价: 配置的长度(如 12米) → 基准价+加价。 */
    private BigDecimal applyLengthPremium(BigDecimal basePrice, String length) {
        Integer premium = resolveLengthPremium(length);
        if (premium == null || premium == 0) {
            return basePrice;
        }
        return basePrice.add(BigDecimal.valueOf(premium));
    }

    private Integer resolveLengthPremium(String length) {
        // 优先采用 md_length_premium 维护的规则; 表为空时回退 yml 与 Java 默认值,
        // 保证「表未初始化 / 迁移未执行」时行为与改造前一致。
        Map<String, Integer> fromTable = lengthPremiumService.activePremiumMap();
        Map<String, Integer> premiumMap = fromTable.isEmpty()
                ? properties.getMatch().getLengthPremium()
                : fromTable;
        if (length == null) {
            return null;
        }
        String normalized = length.trim();
        if (premiumMap.containsKey(normalized)) {
            return premiumMap.get(normalized);
        }
        // 兼容 "12米"/"12 米"/"12M" 之外的纯数字写法: 统一比较米数
        String digits = normalized.replaceAll("[^0-9]", "");
        for (Map.Entry<String, Integer> entry : premiumMap.entrySet()) {
            if (entry.getKey().replaceAll("[^0-9" + LENGTH_METER_SUFFIX + "]", "")
                    .equals(digits + LENGTH_METER_SUFFIX)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private String resolvePriceType(String length, boolean single) {
        Integer premium = resolveLengthPremium(length);
        String base = premium != null && premium != 0 ? length + "(+" + premium + ")" : "基准价";
        return single ? base + "/单规格价" : base;
    }

    private static Integer parseSpec(String spec) {
        if (spec == null) {
            return null;
        }
        try {
            return Integer.valueOf(spec.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private record QuoteKey(String factory, String breed, String material, String spec) {
    }
}
