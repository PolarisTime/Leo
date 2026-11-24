package com.leo.erp.market.supplierprice.service;

import com.leo.erp.common.collab.CollabActiveGuard;
import com.leo.erp.common.collab.CollabStructureNotifier;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.common.support.StatusConstants;
import com.leo.erp.market.supplierprice.domain.entity.SupplierPriceItem;
import com.leo.erp.market.supplierprice.domain.entity.SupplierPriceList;
import com.leo.erp.market.supplierprice.repository.SupplierPriceListRepository;
import com.leo.erp.market.supplierprice.web.dto.QuotedSupplierResponse;
import com.leo.erp.market.supplierprice.web.dto.SupplierPriceGridResponse;
import com.leo.erp.market.supplierprice.web.dto.SupplierPriceListRequests;
import com.leo.erp.master.api.SupplierQuery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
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
    private static final String STATUS_OUT_OF_STOCK = "OUT_OF_STOCK";
    private static final List<String> VALID_STATUSES = List.of(
            STATUS_NORMAL, "PENDING", "BUNDLED", "NEGOTIABLE", STATUS_OUT_OF_STOCK);

    private static final String COLLAB_ROOM_PREFIX = "supplier-price-list:";

    private final SupplierPriceListRepository repository;
    /** 供应商只读端口：跨模块只依赖 master.api，不碰 master 的 entity/repository 内部。 */
    private final SupplierQuery supplierQuery;
    private final SnowflakeIdGenerator snowflakeIdGenerator;
    private CollabActiveGuard collabActiveGuard;
    private CollabStructureNotifier collabStructureNotifier;

    public SupplierPriceService(SupplierPriceListRepository repository,
                                SupplierQuery supplierQuery,
                                SnowflakeIdGenerator snowflakeIdGenerator) {
        this.repository = repository;
        this.supplierQuery = supplierQuery;
        this.snowflakeIdGenerator = snowflakeIdGenerator;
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
     * <p>行只包含**至少有一家报价**的商品：界面要「规格列满」时应由前端叠加商品资料全量规格，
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
     * 查询当前已有有效报价（至少一条非空单价条目）的启用正常供应商列表。
     *
     * <p>与 {@link #lowestQuotes} 保持同一供应商状态口径：经由 {@link SupplierQuery#findActiveNormalByIds}
     * 过滤已停用/已删除供应商；单价为 {@code 0} 属真实价格，按 {@code price IS NOT NULL} 计入。</p>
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

        LocalDate quotedOn = request.quotedOn() == null ? LocalDate.now() : request.quotedOn();
        SupplierPriceList list = new SupplierPriceList();
        list.setId(snowflakeIdGenerator.nextId());
        list.setSupplierId(supplier.id());
        list.setSupplierName(supplier.name());
        list.setBrandName(request.brandName());
        // 兼容列（语义作废，仅满足 NOT NULL）
        list.setReleasedAt(LocalDateTime.now());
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
     * <p>{@code price} 为 {@code null} 的条目一律丢弃（不报价不落条目），避免留下 price=null
     * 的幽灵行；清空格子因此能真正落库。</p>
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
         * 按自然键就地更新，而不是「清空后重新插入」。
         *
         * <p>清空集合再插入新实体时，Hibernate 的 flush 顺序是 insert 先于 orphanRemoval 的 delete，
         * 而 uk_supplier_price_item_key(list_id, category, material, spec, length) 是唯一索引：
         * 第二次保存同一规格就会在 INSERT 上撞唯一键，被全局异常处理映射成 409
         * （真机复现：第一次保存 200，第二次起稳定 409「数据已存在或与现有记录冲突」）。</p>
         *
         * <p>就地更新后：key 相同的条目改价不产生 INSERT；只有真正新增/删除的条目才有写动作，
         * 旧条目的 id 也保持不变（审计与外部引用更稳）。</p>
         */
        Map<String, SupplierPriceItem> byKey = new LinkedHashMap<>();
        for (SupplierPriceItem item : list.getItems()) {
            byKey.put(itemKey(item.getCategory(), item.getMaterial(), item.getSpec(), item.getLength()), item);
        }
        int sortOrder = 0;
        for (SupplierPriceListRequests.Item input : request.items()) {
            if (input.price() == null) {
                continue;
            }
            String key = itemKey(input.category(), input.material(), input.spec(), input.length());
            SupplierPriceItem item = byKey.remove(key);
            if (item == null) {
                item = new SupplierPriceItem();
                item.setId(snowflakeIdGenerator.nextId());
                item.setList(list);
                item.setCategory(input.category());
                item.setMaterial(input.material());
                item.setSpec(input.spec());
                list.getItems().add(item);
            }
            item.setLength(input.length() == null ? "" : input.length());
            item.setPrice(input.price());
            item.setPriceStatus(normalizeStatus(input.priceStatus()));
            item.setRemark(input.remark());
            item.setSortOrder(sortOrder++);
        }
        // 本次未出现的旧条目 = 用户清空的格子，交给 orphanRemoval 删除
        list.getItems().removeAll(byKey.values());
        /*
         * 只改子条目不会把父实体标脏，@Version 也就不会自增（真机复现：改价保存成功但
         * version 一直是 0，前端的乐观锁形同虚设）。这里显式刷新「价格表更新时间」，
         * 既符合业务语义（这一列的价格确实刚变过），也让父实体变脏、版本号随 flush 自增。
         */
        list.setUpdatedAt(LocalDateTime.now());
        /*
         * 必须 flush 后再读版本号：JPA 的 @Version 在 flush 时才自增，若这里只 save()
         * 就 return，响应里的 version 还是保存前的旧值；前端拿旧版本再存一次必 409。
         * 手改 version 会与 JPA 自增叠加导致跳号，所以用 saveAndFlush 让 toColumn 读到新版本。
         */
        repository.saveAndFlush(list);
        return toColumn(list);
    }

    /** 条目的自然键：与唯一索引 `uk_supplier_price_item_key(list_id, category, material, spec, length)` 列一致。 */
    private static String itemKey(String category, String material, Integer spec, String length) {
        return category + "\u0000" + material + "\u0000" + spec + "\u0000" + (length == null ? "" : length);
    }

    /**
     * 现货价取价：某品牌某商品的**最低报价**（排除无货与未报价）。
     *
     * <p>业务确认：默认取最低价，界面上还可以用下拉改选其它供应商。因此这里返回最低价这一条，
     * 供报单比价带出「价格 + 供应商 + 来源价格表」。</p>
     *
     * <p>同价时按供应商名排序取第一个，保证结果稳定（不随查询顺序漂移）。</p>
     */
    @Transactional(readOnly = true)
    public Optional<LowestQuote> findLowestQuote(String brandName,
                                                 String category,
                                                 String material,
                                                 Integer spec,
                                                 String length) {
        List<SupplierPriceItem> items =
                repository.findQuotedItemsByProduct(brandName, category, material, spec, length);
        Map<Long, SupplierQuery.SupplierSnapshot> activeNormalSuppliers = activeNormalSuppliersOf(items);
        return pickLowest(filterActiveNormalSuppliers(items, activeNormalSuppliers));
    }

    /**
     * 批量最低价：按 (品牌, 商品) 各取最低的一家，供报单比价一次填满整张表。
     *
     * <p>与 {@link #findLowestQuote} 同一口径（排除已停用/已删供应商、无货与未报价、
     * 同价按供应商名稳定取第一），只是把 N 次单点查询合成一次分组取最小 —— 两者共用
     * {@link #filterActiveNormalSuppliers} 与 {@link #pickLowest}，避免单点与批量规则分叉。</p>
     *
     * @param brandName 仅取某个品牌；{@code null} 表示全部品牌
     */
    @Transactional(readOnly = true)
    public List<BrandQuote> lowestQuotes(String brandName) {
        List<SupplierPriceItem> items = repository.findQuotedItems(brandName);
        Map<Long, SupplierQuery.SupplierSnapshot> activeNormalSuppliers = activeNormalSuppliersOf(items);
        Map<String, List<SupplierPriceItem>> grouped = new LinkedHashMap<>();
        for (SupplierPriceItem item : filterActiveNormalSuppliers(items, activeNormalSuppliers)) {
            String key = item.getList().getBrandName() + "\u0000" + item.getCategory() + "\u0000"
                    + item.getMaterial() + "\u0000" + item.getSpec() + "\u0000" + item.getLength();
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
        }
        List<BrandQuote> quotes = new ArrayList<>();
        for (List<SupplierPriceItem> candidates : grouped.values()) {
            pickLowest(candidates).ifPresent(lowest -> {
                SupplierPriceItem sample = candidates.get(0);
                SupplierQuery.SupplierSnapshot snapshot = lowest.supplierId() == null
                        ? null
                        : activeNormalSuppliers.get(lowest.supplierId());
                String shortName = snapshot == null || snapshot.shortName() == null || snapshot.shortName().isBlank()
                        ? null
                        : snapshot.shortName();
                quotes.add(new BrandQuote(
                        sample.getList().getBrandName(),
                        sample.getCategory(),
                        sample.getMaterial(),
                        sample.getSpec(),
                        sample.getLength(),
                        lowest.price(),
                        lowest.priceListId(),
                        lowest.supplierId(),
                        lowest.supplierName(),
                        shortName,
                        lowest.updatedAt()));
            });
        }
        return quotes;
    }

    /** 一次批量查询所有候选条目的启用正常供应商，避免 N+1，同时作为过滤停用供应商的唯一数据源。 */
    private Map<Long, SupplierQuery.SupplierSnapshot> activeNormalSuppliersOf(List<SupplierPriceItem> items) {
        if (items.isEmpty()) {
            return Map.of();
        }
        Set<Long> supplierIds = new LinkedHashSet<>();
        for (SupplierPriceItem item : items) {
            Long supplierId = item.getList().getSupplierId();
            if (supplierId != null) {
                supplierIds.add(supplierId);
            }
        }
        if (supplierIds.isEmpty()) {
            return Map.of();
        }
        return supplierQuery.findActiveNormalByIds(supplierIds);
    }

    /** 过滤已停用/已删除供应商的报价条目 —— 单点与批量取最低价共用同一口径。 */
    private List<SupplierPriceItem> filterActiveNormalSuppliers(
            List<SupplierPriceItem> items,
            Map<Long, SupplierQuery.SupplierSnapshot> activeNormalSuppliers) {
        if (items.isEmpty() || activeNormalSuppliers.isEmpty()) {
            return List.of();
        }
        List<SupplierPriceItem> filtered = new ArrayList<>(items.size());
        for (SupplierPriceItem item : items) {
            Long supplierId = item.getList().getSupplierId();
            if (supplierId != null && activeNormalSuppliers.containsKey(supplierId)) {
                filtered.add(item);
            }
        }
        return filtered;
    }

    private void notifyStructureChanged(Long listId, String event) {
        if (collabStructureNotifier != null && listId != null) {
            collabStructureNotifier.notifyChanged(
                    COLLAB_ROOM_PREFIX + listId, event, String.valueOf(listId));
        }
    }

    /**
     * 从候选里挑最低价 —— **取低价的唯一实现**，单点与批量共用。
     *
     * <p>同价时按供应商名排序取第一个，保证结果稳定（不随查询顺序漂移）。</p>
     */
    private Optional<LowestQuote> pickLowest(List<SupplierPriceItem> candidates) {
        return candidates.stream()
                .map(item -> new LowestQuote(
                        item.getList().getId(),
                        item.getList().getSupplierId(),
                        item.getList().getSupplierName(),
                        item.getPrice(),
                        item.getList().getQuotedOn(),
                        // 条目时间优先；历史条目（V217 回填前写入且没被更新过）可能为空，
                        // 回落到表头时间，避免前端显示"未知时间"。
                        item.getUpdatedAt() != null
                                ? item.getUpdatedAt()
                                : item.getList().getUpdatedAt()))
                .min(Comparator.comparing(LowestQuote::price)
                        .thenComparing(LowestQuote::supplierName,
                                Comparator.nullsLast(Comparator.naturalOrder())));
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
            LocalDateTime updatedAt) {
    }

    /** 某品牌某商品的最低报价。 */
    public record LowestQuote(
            Long priceListId,
            Long supplierId,
            String supplierName,
            BigDecimal price,
            LocalDate quotedOn,
            LocalDateTime updatedAt) {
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
        String upper = code.toUpperCase();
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
     * 而每次刷新都换行序。</p>
     */
    private List<SupplierPriceGridResponse.Row> toRows(List<SupplierPriceList> lists) {
        Map<String, SupplierPriceGridResponse.Row> rows = new LinkedHashMap<>();
        for (SupplierPriceList list : lists) {
            Long columnId = list.getId();
            for (SupplierPriceItem item : list.getItems()) {
                String key = item.getCategory() + "|" + item.getMaterial() + "|"
                        + item.getSpec() + "|" + item.getLength();
                SupplierPriceGridResponse.Row row = rows.computeIfAbsent(key, ignored ->
                        new SupplierPriceGridResponse.Row(
                                item.getCategory(), item.getMaterial(), item.getSpec(),
                                item.getLength(), new LinkedHashMap<>(), new LinkedHashMap<>(),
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
