package com.leo.erp.market.supplierprice.service;

import com.leo.erp.common.collab.CollabActiveGuard;
import com.leo.erp.common.collab.CollabStructureNotifier;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.ProductLengthNormalizer;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.market.supplierprice.SupplierPriceProperties;
import com.leo.erp.market.supplierprice.domain.entity.SupplierPriceItem;
import com.leo.erp.market.supplierprice.domain.entity.SupplierPriceList;
import com.leo.erp.market.supplierprice.repository.SupplierPriceListRepository;
import com.leo.erp.market.supplierprice.web.dto.QuotedSupplierResponse;
import com.leo.erp.market.supplierprice.web.dto.SupplierPriceGridResponse;
import com.leo.erp.market.supplierprice.web.dto.SupplierPriceListRequests;
import com.leo.erp.master.api.MaterialQuery;
import com.leo.erp.master.api.SupplierQuery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 供应商价格表（比价一手价）服务。
 *
 * <p><b>界面形态</b>：一个品牌一张表，规格做行、供应商做列。存储上是「(品牌, 供应商) 一条表头 +
 * 该供应商的规格条目」，把同一品牌下的表头并排就是列。</p>
 *
 * <p><b>不保留历史版本</b>（业务确认：旧价格表不能按旧价开货，留着只会误用）：
 * 改价直接覆盖条目，一张表头在唯一索引
 * {@code uk_supplier_price_list_supplier_brand} 下每个供应商只能有一条。</p>
 */
@Service
public class SupplierPriceService {

    /** 报价状态枚举（与库里的 CHECK 约束一致）。 */
    public static final String STATUS_NORMAL = "NORMAL";
    public static final String STATUS_OUT_OF_STOCK = "OUT_OF_STOCK";
    private static final List<String> VALID_STATUSES = List.of(
            STATUS_NORMAL, "PENDING", "BUNDLED", "NEGOTIABLE", STATUS_OUT_OF_STOCK);

    private static final String COLLAB_ROOM_PREFIX = "supplier-price-list:";
    private static final String KEY_SEPARATOR = "\u0000";

    private final SupplierPriceListRepository repository;
    /** 供应商只读端口：跨模块只依赖 master.api，不碰 master 的 entity/repository 内部。 */
    private final SupplierQuery supplierQuery;
    /** 商品只读端口：用于过滤已禁用/已删除商品的僵尸报价。 */
    private final MaterialQuery materialQuery;
    private final SnowflakeIdGenerator snowflakeIdGenerator;
    private final SupplierPriceProperties properties;
    private final Clock clock;
    private CollabActiveGuard collabActiveGuard;
    private CollabStructureNotifier collabStructureNotifier;

    @Autowired
    public SupplierPriceService(SupplierPriceListRepository repository,
                                SupplierQuery supplierQuery,
                                MaterialQuery materialQuery,
                                SnowflakeIdGenerator snowflakeIdGenerator,
                                SupplierPriceProperties properties,
                                Clock clock) {
        this.repository = repository;
        this.supplierQuery = supplierQuery;
        this.materialQuery = materialQuery;
        this.snowflakeIdGenerator = snowflakeIdGenerator;
        this.properties = properties == null ? new SupplierPriceProperties() : properties;
        this.clock = clock == null ? Clock.systemDefaultZone() : clock;
    }

    @Autowired(required = false)
    void setCollabActiveGuard(CollabActiveGuard collabActiveGuard) {
        this.collabActiveGuard = collabActiveGuard;
    }

    @Autowired(required = false)
    void setCollabStructureNotifier(CollabStructureNotifier collabStructureNotifier) {
        this.collabStructureNotifier = collabStructureNotifier;
    }

    /**
     * 某品牌的整张价格表（列 + 行）。
     *
     * <p>行只包含**至少有一家报价或无货标记**的商品：界面要「规格列满」时应由前端叠加商品资料全量规格，
     * 后端不重复维护一份规格主数据（那会变成同一口径的第二个实现）。</p>
     */
    @Transactional(readOnly = true)
    public SupplierPriceGridResponse grid(String brandName) {
        List<SupplierPriceList> lists =
                repository.findByBrandNameAndDeletedFlagFalseOrderBySupplierNameAsc(brandName);
        List<SupplierPriceGridResponse.Column> columns = lists.stream()
                .map(this::toColumn)
                .toList();
        return new SupplierPriceGridResponse(brandName, columns, toRows(lists));
    }

    /**
     * 查询当前已有有效报价（至少一条 {@code price > 0} 且非 {@code OUT_OF_STOCK} 条目）的启用正常供应商列表。
     *
     * <p>与 {@link #lowestQuotes} 保持同一供应商状态口径：SQL 与 {@link SupplierQuery#findActiveNormalByIds}
     * 双重过滤已停用/已删除供应商，且排除 {@code price <= 0} 与无货条目。</p>
     */
    @Transactional(readOnly = true)
    public List<QuotedSupplierResponse> quotedSuppliers() {
        List<SupplierPriceListRepository.QuotedSupplierCount> counts =
                repository.findQuotedSupplierCounts();
        if (counts.isEmpty()) {
            return List.of();
        }
        Set<Long> supplierIds = new LinkedHashSet<>();
        for (SupplierPriceListRepository.QuotedSupplierCount row : counts) {
            if (row.getSupplierId() != null) {
                supplierIds.add(row.getSupplierId());
            }
        }
        if (supplierIds.isEmpty()) {
            return List.of();
        }
        Map<Long, SupplierQuery.SupplierSnapshot> activeNormalSuppliers =
                supplierQuery.findActiveNormalByIds(supplierIds);
        if (activeNormalSuppliers.isEmpty()) {
            return List.of();
        }
        List<QuotedSupplierResponse> result = new ArrayList<>();
        for (SupplierPriceListRepository.QuotedSupplierCount row : counts) {
            Long supplierId = row.getSupplierId();
            Long itemCount = row.getQuotedItemCount();
            if (supplierId == null || !activeNormalSuppliers.containsKey(supplierId)) {
                continue;
            }
            if (itemCount == null || itemCount <= 0L) {
                continue;
            }
            result.add(new QuotedSupplierResponse(supplierId, itemCount));
        }
        return result;
    }

    /**
     * 在品牌表里增加一列（接入一家供应商）。
     *
     * <p>重复接入同一供应商返回 409：库里有唯一索引兜底，这里先探测是为了给出可读文案而不是
     * 让用户看到约束冲突堆栈。</p>
     */
    @Transactional
    public SupplierPriceGridResponse.Column addColumn(SupplierPriceListRequests.AddColumn request) {
        SupplierQuery.SupplierSnapshot supplier = supplierQuery
                .findActiveNormalById(request.supplierId())
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.NOT_FOUND, "供应商不存在、已删除或已停用: " + request.supplierId()));
        repository.findBySupplierIdAndBrandNameAndDeletedFlagFalse(
                        request.supplierId(), request.brandName())
                .ifPresent(existing -> {
                    throw new BusinessException(ErrorCode.CONCURRENT_MODIFICATION,
                            "该供应商在此品牌下已有价格表，请直接编辑");
                });

        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate quotedOn = request.quotedOn() == null ? now.toLocalDate() : request.quotedOn();
        SupplierPriceList list = new SupplierPriceList();
        list.setId(snowflakeIdGenerator.nextId());
        list.setSupplierId(supplier.id());
        list.setSupplierName(supplier.name());
        list.setBrandName(request.brandName());
        // 兼容列（语义作废，仅满足 NOT NULL）
        list.setReleasedAt(now);
        list.setEffectiveFrom(quotedOn);
        // status 是兼容列(NOT NULL, 新行恒为 ACTIVE): 实体字段默认值已给出, 这里不再直写 setStatus,
        // 避免绕过状态写入白名单(该列不承载状态流转, 见 SupplierPriceList 类注释)。
        list.setQuotedOn(quotedOn);
        list.setWarehouse(request.warehouse());
        list.setRemark(request.remark());
        list.setVersion(0L);
        repository.save(list);
        notifyStructureChanged(list.getId(), "list-created");
        return toColumn(list);
    }

    /** 去掉一列：软删除表头，条目随聚合根一起不再可见（不物理删除，保留审计痕迹）。 */
    @Transactional
    public void removeColumn(Long listId) {
        SupplierPriceList list = requireList(listId);
        list.setDeletedFlag(true);
        repository.save(list);
        notifyStructureChanged(listId, "list-deleted");
    }

    /**
     * 保存某列的全部格子（整组替换）。
     *
     * <p>为什么整组替换而不是逐格 PATCH：界面一次提交的就是这一列当前的完整内容，
     * 逐格对比会引入「哪一格被删了」的推断；整组替换语义确定，且天然幂等。</p>
     *
     * <p>三态语义：{@code price == null} 仅在 {@code priceStatus == OUT_OF_STOCK}（空格显式标无货）
     * 时允许落库；其余状态传 {@code price == null} 拒绝（422）；未出现在 {@code items} 里的旧条目
     * 视为空格并由 orphanRemoval 删除。</p>
     *
     * <p>仅当条目新增或 {@code price}/{@code priceStatus}/{@code remark} 实际变更时才更新
     * {@code item.updatedAt}；单纯因为前后增删行引起的 {@code sortOrder} 位移不得刷新
     * {@code item.updatedAt}，避免污染现货价修改时间与 1 天过期判定。</p>
     */
    @Transactional
    public SupplierPriceGridResponse.Column saveItems(Long listId,
                                                      SupplierPriceListRequests.SaveItems request) {
        if (collabActiveGuard != null) {
            collabActiveGuard.assertNotActive(COLLAB_ROOM_PREFIX + listId);
        }
        SupplierPriceList list = requireList(listId);
        if (!Objects.equals(list.getVersion(), request.expectedVersion())) {
            throw new BusinessException(ErrorCode.CONCURRENT_MODIFICATION,
                    "该价格表已被他人修改，请刷新后重试");
        }
        /*
         * 按规范化自然键就地更新（盘螺空定尺与 "-" 归一为同一键），避免 Hibernate flush 先 INSERT
         * 再 DELETE 撞 uk_supplier_price_item_key(list_id, category, material, spec, length)。
         */
        Map<String, SupplierPriceItem> byKey = new LinkedHashMap<>();
        List<SupplierPriceItem> duplicatesToRemove = new ArrayList<>();
        for (SupplierPriceItem existing : list.getItems()) {
            String key = itemKey(existing.getCategory(), existing.getMaterial(),
                    existing.getSpec(), existing.getLength());
            SupplierPriceItem prev = byKey.putIfAbsent(key, existing);
            if (prev != null) {
                if (ProductLengthNormalizer.NO_LENGTH.equals(existing.getLength())
                        && !ProductLengthNormalizer.NO_LENGTH.equals(prev.getLength())) {
                    duplicatesToRemove.add(prev);
                    byKey.put(key, existing);
                } else {
                    duplicatesToRemove.add(existing);
                }
            }
        }
        LocalDateTime now = LocalDateTime.now(clock);
        int sortOrder = 0;
        for (SupplierPriceListRequests.Item input : request.items()) {
            String normalizedStatus = normalizeStatus(input.priceStatus());
            if (input.price() == null && !STATUS_OUT_OF_STOCK.equals(normalizedStatus)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                        "未填写单价时仅允许标记为无货(OUT_OF_STOCK)");
            }
            String normalizedLength = ProductLengthNormalizer.normalizeForCategory(
                    input.category(), input.length());
            String normalizedRemark = normalizeRemark(input.remark());
            String key = itemKey(input.category(), input.material(), input.spec(), normalizedLength);
            SupplierPriceItem item = byKey.remove(key);
            if (item == null) {
                item = new SupplierPriceItem();
                item.setId(snowflakeIdGenerator.nextId());
                item.setList(list);
                item.setCategory(input.category());
                item.setMaterial(input.material());
                item.setSpec(input.spec());
                item.setLength(normalizedLength);
                item.setPrice(input.price());
                item.setPriceStatus(normalizedStatus);
                item.setRemark(normalizedRemark);
                item.setSortOrder(sortOrder++);
                item.setUpdatedAt(now);
                list.getItems().add(item);
                continue;
            }
            boolean contentChanged = priceChanged(item.getPrice(), input.price())
                    || !Objects.equals(item.getPriceStatus(), normalizedStatus)
                    || !Objects.equals(normalizeRemark(item.getRemark()), normalizedRemark);
            if (!Objects.equals(item.getLength(), normalizedLength)) {
                item.setLength(normalizedLength);
            }
            if (contentChanged) {
                item.setPrice(input.price());
                item.setPriceStatus(normalizedStatus);
                item.setRemark(normalizedRemark);
                item.setUpdatedAt(now);
            }
            int nextSortOrder = sortOrder++;
            if (!Objects.equals(item.getSortOrder(), nextSortOrder)) {
                item.setSortOrder(nextSortOrder);
            }
        }
        // 本次未出现的旧条目（及历史重复的空定尺盘螺条目）交给 orphanRemoval 删除
        if (!duplicatesToRemove.isEmpty()) {
            list.getItems().removeAll(duplicatesToRemove);
        }
        list.getItems().removeAll(byKey.values());
        /*
         * 只改子条目不会把父实体标脏，@Version 也就不会自增（真机复现：改价保存成功但
         * version 一直是 0，前端的乐观锁形同虚设）。这里显式刷新「价格表更新时间」，
         * 既符合业务语义（这一列的价格确实刚变过），也让父实体变脏、版本号随 flush 自增。
         */
        list.setUpdatedAt(now);
        /*
         * 必须 flush 后再读版本号：JPA 的 @Version 在 flush 时才自增，若这里只 save()
         * 就 return，响应里的 version 还是保存前的旧值；前端拿旧版本再存一次必 409。
         */
        repository.saveAndFlush(list);
        return toColumn(list);
    }

    /** 条目的自然键：与唯一索引 `uk_supplier_price_item_key` 对齐，且盘螺空定尺归一为 `"-"`。 */
    private static String itemKey(String category, String material, Integer spec, String length) {
        String normalizedLength = ProductLengthNormalizer.normalizeForCategory(category, length);
        return category + KEY_SEPARATOR + material + KEY_SEPARATOR + spec + KEY_SEPARATOR + normalizedLength;
    }

    /** 备注统一口径：空串与 null 等价（与 collab-server 写 NULL 对齐），非空文本原样保留。 */
    private static String normalizeRemark(String remark) {
        return remark == null || remark.isEmpty() ? null : remark;
    }

    private static boolean priceChanged(BigDecimal previous, BigDecimal current) {
        if (previous == null || current == null) {
            return previous != current;
        }
        return previous.compareTo(current) != 0;
    }

    /**
     * 现货价取价：某品牌某商品的**最低有效报价**（排除无货、{@code <= 0}、超期与僵尸报价）。
     *
     * <p>同价时按有效更新时间倒序（最新优先）、再按供应商名与供应商 ID 升序决定主供应商，
     * 并在 {@code tiedSuppliers} 返回全部并列最低价供应商。</p>
     */
    @Transactional(readOnly = true)
    public Optional<LowestQuote> findLowestQuote(String brandName,
                                                 String category,
                                                 String material,
                                                 Integer spec,
                                                 String length) {
        List<SupplierPriceItem> items = repository.findQuotedItemsByProduct(
                brandName,
                ProductLengthNormalizer.queryCategoriesFor(category),
                material,
                spec,
                ProductLengthNormalizer.queryLengthsFor(category, length));
        EligibleContext context = filterEligibleItems(items);
        return pickLowest(context.items(), context.activeNormalSuppliers());
    }

    /**
     * 批量最低价：按 (品牌, 商品) 各取最低价及全部并列供应商，供报单比价一次填满整张表。
     *
     * <p>与 {@link #findLowestQuote} 共用 {@link #filterEligibleItems} 与 {@link #pickLowest}，
     * 保证单点与批量规则完全一致且无 N+1 查询。</p>
     *
     * @param brandName 仅取某个品牌；{@code null} 表示全部品牌
     */
    @Transactional(readOnly = true)
    public List<BrandQuote> lowestQuotes(String brandName) {
        List<SupplierPriceItem> items = repository.findQuotedItems(brandName);
        EligibleContext context = filterEligibleItems(items);
        Map<String, List<SupplierPriceItem>> grouped = new LinkedHashMap<>();
        for (SupplierPriceItem item : context.items()) {
            String normalizedLength = ProductLengthNormalizer.normalizeForCategory(
                    item.getCategory(), item.getLength());
            String key = trimText(item.getList().getBrandName()) + KEY_SEPARATOR
                    + ProductLengthNormalizer.canonicalCategory(item.getCategory()) + KEY_SEPARATOR
                    + trimText(item.getMaterial()) + KEY_SEPARATOR
                    + item.getSpec() + KEY_SEPARATOR
                    + normalizedLength;
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
        }
        List<BrandQuote> quotes = new ArrayList<>();
        for (List<SupplierPriceItem> candidates : grouped.values()) {
            pickLowest(candidates, context.activeNormalSuppliers()).ifPresent(lowest -> {
                SupplierPriceItem sample = candidates.get(0);
                SupplierQuery.SupplierSnapshot snapshot = lowest.supplierId() == null
                        ? null
                        : context.activeNormalSuppliers().get(lowest.supplierId());
                String shortName = normalizeShortName(snapshot);
                String normalizedLength = ProductLengthNormalizer.normalizeForCategory(
                        sample.getCategory(), sample.getLength());
                quotes.add(new BrandQuote(
                        sample.getList().getBrandName(),
                        sample.getCategory(),
                        sample.getMaterial(),
                        sample.getSpec(),
                        normalizedLength,
                        lowest.price(),
                        lowest.priceListId(),
                        lowest.supplierId(),
                        lowest.supplierName(),
                        shortName,
                        lowest.updatedAt(),
                        lowest.priceStatus(),
                        lowest.remark(),
                        lowest.tiedSuppliers()));
            });
        }
        return quotes;
    }

    /**
     * 过滤最低报价的全部有效候选（单点与批量唯一实现，批量查库无 N+1）：
     * <ol>
     *   <li>单价严格大于 0 且非 {@code OUT_OF_STOCK}；</li>
     *   <li>有效更新时间（条目优先，缺省回落表头）在配置有效期（默认 1 天）之内；</li>
     *   <li>供应商处于启用正常态（{@code md_supplier} 未删且 {@code NORMAL}）；</li>
     *   <li>供应商当前仍经营该品牌，且未违背该品牌的规格白名单（如已配置）；</li>
     *   <li>对应 {@code md_material} 处于启用正常态（未停用/未删除）。</li>
     * </ol>
     */
    private EligibleContext filterEligibleItems(List<SupplierPriceItem> items) {
        if (items == null || items.isEmpty()) {
            return new EligibleContext(List.of(), Map.of());
        }
        LocalDateTime cutoff = expiryCutoff();
        List<SupplierPriceItem> freshPositive = new ArrayList<>(items.size());
        Set<Long> supplierIds = new LinkedHashSet<>();
        for (SupplierPriceItem item : items) {
            if (!isPositiveAvailableQuote(item) || !isFresh(item, cutoff)) {
                continue;
            }
            if (item.getList() == null || item.getList().getSupplierId() == null) {
                continue;
            }
            freshPositive.add(item);
            supplierIds.add(item.getList().getSupplierId());
        }
        if (freshPositive.isEmpty()) {
            return new EligibleContext(List.of(), Map.of());
        }

        Map<Long, SupplierQuery.SupplierSnapshot> activeNormalSuppliers =
                supplierQuery.findActiveNormalByIds(supplierIds);
        if (activeNormalSuppliers.isEmpty()) {
            return new EligibleContext(List.of(), Map.of());
        }

        Map<Long, SupplierQuery.SupplierQuoteScope> quoteScopes =
                supplierQuery.findQuoteScopesByIds(activeNormalSuppliers.keySet());
        Set<ActiveMaterialKey> activeMaterialKeys = loadActiveMaterialKeys();

        List<SupplierPriceItem> eligible = new ArrayList<>(freshPositive.size());
        for (SupplierPriceItem item : freshPositive) {
            Long supplierId = item.getList().getSupplierId();
            if (!activeNormalSuppliers.containsKey(supplierId)) {
                continue;
            }
            if (!matchesSupplierScope(item, quoteScopes.get(supplierId))) {
                continue;
            }
            if (!matchesActiveMaterial(item, activeMaterialKeys)) {
                continue;
            }
            eligible.add(item);
        }
        return new EligibleContext(eligible, activeNormalSuppliers);
    }

    private LocalDateTime expiryCutoff() {
        int maxAgeDays = properties.getMaxAgeDays();
        if (maxAgeDays <= 0) {
            return null;
        }
        return LocalDateTime.now(clock).minus(Duration.ofDays(maxAgeDays));
    }

    private static boolean isPositiveAvailableQuote(SupplierPriceItem item) {
        if (item == null || item.getPrice() == null || item.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            return false;
        }
        return !STATUS_OUT_OF_STOCK.equalsIgnoreCase(item.getPriceStatus());
    }

    private static LocalDateTime effectiveUpdatedAt(SupplierPriceItem item) {
        if (item.getUpdatedAt() != null) {
            return item.getUpdatedAt();
        }
        return item.getList() == null ? null : item.getList().getUpdatedAt();
    }

    private static boolean isFresh(SupplierPriceItem item, LocalDateTime cutoff) {
        if (cutoff == null) {
            return true;
        }
        LocalDateTime updatedAt = effectiveUpdatedAt(item);
        return updatedAt != null && !updatedAt.isBefore(cutoff);
    }

    private static boolean matchesSupplierScope(SupplierPriceItem item, SupplierQuery.SupplierQuoteScope scope) {
        if (scope == null) {
            return false;
        }
        String brandName = trimText(item.getList().getBrandName());
        if (!scope.activeBrands().contains(brandName)) {
            return false;
        }
        Set<SupplierQuery.BrandSpecKey> whitelist = scope.brandSpecWhitelists().get(brandName);
        if (whitelist == null || whitelist.isEmpty()) {
            return true;
        }
        SupplierQuery.BrandSpecKey itemKey = new SupplierQuery.BrandSpecKey(
                ProductLengthNormalizer.canonicalCategory(item.getCategory()),
                trimText(item.getMaterial()),
                item.getSpec(),
                ProductLengthNormalizer.normalizeForCategory(item.getCategory(), item.getLength()));
        return whitelist.contains(itemKey);
    }

    private Set<ActiveMaterialKey> loadActiveMaterialKeys() {
        List<MaterialQuery.MaterialSnapshot> products = materialQuery.findActiveProducts();
        if (products == null || products.isEmpty()) {
            return Set.of();
        }
        Set<ActiveMaterialKey> keys = new HashSet<>(products.size() * 2);
        for (MaterialQuery.MaterialSnapshot product : products) {
            Integer spec = parseMaterialSpec(product.spec());
            if (spec == null) {
                continue;
            }
            keys.add(new ActiveMaterialKey(
                    trimText(product.brand()),
                    ProductLengthNormalizer.canonicalCategory(product.category()),
                    trimText(product.material()),
                    spec,
                    ProductLengthNormalizer.normalizeForCategory(product.category(), product.length())));
        }
        return keys;
    }

    private static boolean matchesActiveMaterial(SupplierPriceItem item, Set<ActiveMaterialKey> activeMaterialKeys) {
        if (activeMaterialKeys.isEmpty()) {
            return false;
        }
        ActiveMaterialKey key = new ActiveMaterialKey(
                trimText(item.getList().getBrandName()),
                ProductLengthNormalizer.canonicalCategory(item.getCategory()),
                trimText(item.getMaterial()),
                item.getSpec(),
                ProductLengthNormalizer.normalizeForCategory(item.getCategory(), item.getLength()));
        return activeMaterialKeys.contains(key);
    }

    private static Integer parseMaterialSpec(String rawSpec) {
        if (rawSpec == null) {
            return null;
        }
        String normalized = rawSpec.trim();
        if (normalized.isEmpty()) {
            return null;
        }
        if (normalized.startsWith("Φ") || normalized.startsWith("φ")
                || normalized.startsWith("Ø") || normalized.startsWith("ø")) {
            normalized = normalized.substring(1).trim();
        }
        if (normalized.toLowerCase(Locale.ROOT).endsWith("mm")) {
            normalized = normalized.substring(0, normalized.length() - 2).trim();
        }
        try {
            int spec = Integer.parseInt(normalized);
            return spec > 0 ? spec : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void notifyStructureChanged(Long listId, String event) {
        if (collabStructureNotifier != null && listId != null) {
            collabStructureNotifier.notifyChanged(
                    COLLAB_ROOM_PREFIX + listId, event, String.valueOf(listId));
        }
    }

    /**
     * 从候选里挑最低价与全部并列供应商 —— **取低价的唯一实现**，单点与批量共用。
     *
     * <p>二次防御性排除 {@code price <= 0} 与 {@code OUT_OF_STOCK}；同价时按
     * 有效 {@code updatedAt DESC}（最新报价胜出）、{@code supplierName ASC}、{@code supplierId ASC}
     * 稳定排序，并在 {@code tiedSuppliers} 返回全部同最低价供应商。</p>
     */
    private Optional<LowestQuote> pickLowest(List<SupplierPriceItem> candidates,
                                             Map<Long, SupplierQuery.SupplierSnapshot> activeNormalSuppliers) {
        List<QuoteCandidate> valid = new ArrayList<>();
        for (SupplierPriceItem item : candidates) {
            if (!isPositiveAvailableQuote(item) || item.getList() == null) {
                continue;
            }
            Long supplierId = item.getList().getSupplierId();
            SupplierQuery.SupplierSnapshot snapshot = supplierId == null || activeNormalSuppliers == null
                    ? null
                    : activeNormalSuppliers.get(supplierId);
            String priceStatus = item.getPriceStatus() == null || item.getPriceStatus().isBlank()
                    ? STATUS_NORMAL
                    : item.getPriceStatus().trim().toUpperCase(Locale.ROOT);
            valid.add(new QuoteCandidate(
                    item.getList().getId(),
                    supplierId,
                    item.getList().getSupplierName(),
                    normalizeShortName(snapshot),
                    item.getPrice(),
                    item.getList().getQuotedOn(),
                    effectiveUpdatedAt(item),
                    priceStatus,
                    item.getRemark()));
        }
        if (valid.isEmpty()) {
            return Optional.empty();
        }
        valid.sort(Comparator.comparing(QuoteCandidate::price)
                .thenComparing(QuoteCandidate::updatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(QuoteCandidate::supplierName, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(QuoteCandidate::supplierId, Comparator.nullsLast(Comparator.naturalOrder())));

        QuoteCandidate winner = valid.get(0);
        BigDecimal minPrice = winner.price();
        List<TiedSupplier> tiedSuppliers = new ArrayList<>();
        for (QuoteCandidate candidate : valid) {
            if (candidate.price().compareTo(minPrice) != 0) {
                break;
            }
            tiedSuppliers.add(new TiedSupplier(
                    candidate.supplierId(),
                    candidate.supplierName(),
                    candidate.shortName(),
                    candidate.priceListId(),
                    candidate.updatedAt(),
                    candidate.priceStatus(),
                    candidate.remark()));
        }
        return Optional.of(new LowestQuote(
                winner.priceListId(),
                winner.supplierId(),
                winner.supplierName(),
                winner.price(),
                winner.quotedOn(),
                winner.updatedAt(),
                winner.priceStatus(),
                winner.remark(),
                tiedSuppliers));
    }

    private static String normalizeShortName(SupplierQuery.SupplierSnapshot snapshot) {
        if (snapshot == null || snapshot.shortName() == null || snapshot.shortName().isBlank()) {
            return null;
        }
        return snapshot.shortName();
    }

    private static String trimText(String value) {
        return value == null ? "" : value.trim();
    }

    /** 同价并列供应商摘要（按 updatedAt DESC → supplierName ASC → supplierId ASC 排序）。 */
    public record TiedSupplier(
            Long supplierId,
            String supplierName,
            String shortName,
            Long priceListId,
            LocalDateTime updatedAt,
            String priceStatus,
            String remark) {
    }

    /**
     * 批量最低价的一行：带商品与品牌，前端可直接落到「品牌列 × 商品行」的格子上。
     *
     * <p>与 {@link LowestQuote} 的差别只在"带不带定位信息"：单点查询调用方已经知道商品，
     * 批量查询必须由服务端告诉它这是哪一格。</p>
     */
    public record BrandQuote(
            String brandName,
            String category,
            String material,
            Integer spec,
            String length,
            BigDecimal price,
            Long priceListId,
            Long supplierId,
            String supplierName,
            /** 供应商简称（主数据 md_supplier.short_name）；缺失时为 null，前端回退全称。 */
            String supplierShortName,
            /** 该现货价最后一次修改时间：报单比价的「现货价修改时间」直接展示它。 */
            LocalDateTime updatedAt,
            /** 主最低价报价状态（NORMAL / PENDING / BUNDLED / NEGOTIABLE）。 */
            String priceStatus,
            /** 主最低价备注（可空）。 */
            String remark,
            /** 所有同最低价的并列供应商（首项恒为主供应商，供前端悬浮展示）。 */
            List<TiedSupplier> tiedSuppliers) {

        public BrandQuote {
            tiedSuppliers = tiedSuppliers == null ? List.of() : List.copyOf(tiedSuppliers);
        }
    }

    /** 某品牌某商品的最低报价。 */
    public record LowestQuote(
            Long priceListId,
            Long supplierId,
            String supplierName,
            BigDecimal price,
            LocalDate quotedOn,
            LocalDateTime updatedAt,
            String priceStatus,
            String remark,
            List<TiedSupplier> tiedSuppliers) {

        public LowestQuote {
            tiedSuppliers = tiedSuppliers == null ? List.of() : List.copyOf(tiedSuppliers);
        }
    }

    private record EligibleContext(
            List<SupplierPriceItem> items,
            Map<Long, SupplierQuery.SupplierSnapshot> activeNormalSuppliers) {
    }

    private record ActiveMaterialKey(
            String brand,
            String category,
            String material,
            Integer spec,
            String length) {
    }

    private record QuoteCandidate(
            Long priceListId,
            Long supplierId,
            String supplierName,
            String shortName,
            BigDecimal price,
            LocalDate quotedOn,
            LocalDateTime updatedAt,
            String priceStatus,
            String remark) {
    }

    private SupplierPriceList requireList(Long listId) {
        return repository.findByIdAndDeletedFlagFalse(listId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.NOT_FOUND, "价格表不存在或已删除: " + listId));
    }

    private String normalizeStatus(String status) {
        String code = StatusConstants.toCode(status);
        if (code == null) {
            return STATUS_NORMAL;
        }
        String upper = code.toUpperCase(Locale.ROOT);
        if (!VALID_STATUSES.contains(upper)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "未知的报价状态: " + status);
        }
        return upper;
    }

    private SupplierPriceGridResponse.Column toColumn(SupplierPriceList list) {
        return new SupplierPriceGridResponse.Column(
                list.getId(),
                list.getSupplierId(),
                list.getSupplierName(),
                list.getQuotedOn(),
                list.getUpdatedAt(),
                list.getWarehouse(),
                list.getVersion());
    }

    /**
     * 把各列的条目按商品聚成行。
     *
     * <p>用 {@link LinkedHashMap} 保序：行顺序按首次出现的顺序稳定下来，界面不会因为并发保存
     * 而每次刷新都换行序；盘螺历史空定尺与 {@code "-"} 统一合并至 {@code "-"} 行。</p>
     */
    private List<SupplierPriceGridResponse.Row> toRows(List<SupplierPriceList> lists) {
        Map<String, SupplierPriceGridResponse.Row> rows = new LinkedHashMap<>();
        for (SupplierPriceList list : lists) {
            Long columnId = list.getId();
            for (SupplierPriceItem item : list.getItems()) {
                String normalizedLength = ProductLengthNormalizer.normalizeForCategory(
                        item.getCategory(), item.getLength());
                String key = item.getCategory() + "|" + item.getMaterial() + "|"
                        + item.getSpec() + "|" + normalizedLength;
                SupplierPriceGridResponse.Row row = rows.computeIfAbsent(key, ignored ->
                        new SupplierPriceGridResponse.Row(
                                item.getCategory(), item.getMaterial(), item.getSpec(),
                                normalizedLength, new LinkedHashMap<>(), new LinkedHashMap<>(),
                                new LinkedHashMap<>()));
                if (item.getPrice() != null) {
                    row.prices().put(columnId, item.getPrice());
                }
                row.priceStatuses().put(columnId, item.getPriceStatus());
                if (item.getRemark() != null) {
                    row.remarks().put(columnId, item.getRemark());
                }
            }
        }
        return new ArrayList<>(rows.values());
    }
}
