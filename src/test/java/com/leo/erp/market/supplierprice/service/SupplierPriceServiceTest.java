package com.leo.erp.market.supplierprice.service;

import com.leo.erp.common.collab.CollabActiveGuard;
import com.leo.erp.common.collab.CollabStructureNotifier;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.market.supplierprice.SupplierPriceProperties;
import com.leo.erp.market.supplierprice.domain.entity.SupplierPriceItem;
import com.leo.erp.market.supplierprice.domain.entity.SupplierPriceList;
import com.leo.erp.market.supplierprice.repository.SupplierPriceListRepository;
import com.leo.erp.market.supplierprice.web.dto.QuotedSupplierResponse;
import com.leo.erp.market.supplierprice.web.dto.SupplierPriceGridResponse;
import com.leo.erp.market.supplierprice.web.dto.SupplierPriceListRequests;
import com.leo.erp.master.api.MaterialQuery;
import com.leo.erp.master.api.SupplierQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 供应商价格表（比价一手价）的核心口径。
 *
 * <p>覆盖：最低价排除 {@code <= 0}/无货/超期（默认 1 天）/停用供应商/僵尸报价；同价多供应商按
 * {@code updatedAt DESC -> supplierName ASC -> supplierId ASC} 稳定排序并透出 {@code tiedSuppliers}
 * 与 {@code priceStatus}；整列保存仅在内容实际变化时刷新 {@code updatedAt}；盘螺空定尺归一 {@code "-"}；
 * 以及空格无货（{@code price=null + OUT_OF_STOCK}）三态校验。</p>
 */
class SupplierPriceServiceTest {

    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 25, 16, 0, 0);
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW.atZone(SHANGHAI).toInstant(), SHANGHAI);

    private final SupplierPriceListRepository repository = mock(SupplierPriceListRepository.class);
    private final SupplierQuery supplierQuery = mock(SupplierQuery.class);
    private final MaterialQuery materialQuery = mock(MaterialQuery.class);
    private final SnowflakeIdGenerator idGenerator = mock(SnowflakeIdGenerator.class);
    private final SupplierPriceProperties properties = new SupplierPriceProperties();
    private final SupplierPriceService service = new SupplierPriceService(
            repository, supplierQuery, materialQuery, idGenerator, properties, FIXED_CLOCK);

    @BeforeEach
    void setUpDefaults() {
        when(supplierQuery.findQuoteScopesByIds(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            Map<Long, SupplierQuery.SupplierQuoteScope> scopes = new LinkedHashMap<>();
            for (Long id : ids) {
                scopes.put(id, new SupplierQuery.SupplierQuoteScope(Set.of("中天"), Map.of()));
            }
            return scopes;
        });
        when(materialQuery.findActiveProducts()).thenReturn(List.of(
                new MaterialQuery.MaterialSnapshot(1L, "M-1", "中天", "HRB400E", "螺纹钢", "12", "9米"),
                new MaterialQuery.MaterialSnapshot(2L, "M-2", "中天", "HRB400E", "盘螺", "8", "-")));
    }

    private static SupplierPriceList list(String supplierName, String price) {
        return list(1L, 11L, supplierName, price);
    }

    private static SupplierPriceList list(Long listId, Long supplierId, String supplierName, String price) {
        return list(listId, supplierId, supplierName, "中天", "直条", "HRB400E", 12, "9米",
                price, SupplierPriceService.STATUS_NORMAL, null, NOW.minusHours(2));
    }

    private static SupplierPriceList list(Long listId,
                                          Long supplierId,
                                          String supplierName,
                                          String brandName,
                                          String category,
                                          String material,
                                          int spec,
                                          String length,
                                          String price,
                                          String priceStatus,
                                          String remark,
                                          LocalDateTime itemUpdatedAt) {
        SupplierPriceList list = new SupplierPriceList();
        list.setId(listId);
        list.setSupplierId(supplierId);
        list.setSupplierName(supplierName);
        list.setBrandName(brandName);
        list.setQuotedOn(LocalDate.of(2026, 12, 25));
        list.setUpdatedAt(itemUpdatedAt);
        list.setVersion(3L);
        SupplierPriceItem item = new SupplierPriceItem();
        item.setId(100L + listId);
        item.setList(list);
        item.setCategory(category);
        item.setMaterial(material);
        item.setSpec(spec);
        item.setLength(length);
        item.setPrice(price == null ? null : new BigDecimal(price));
        item.setPriceStatus(priceStatus);
        item.setRemark(remark);
        item.setUpdatedAt(itemUpdatedAt);
        list.getItems().add(item);
        return list;
    }

    @Test
    /** 默认取最低价；支持直条/螺纹钢品类别名与盘螺空定尺兼容查询。 */
    void findLowestQuote_picksLowestPriceAndReturnsTiedSuppliers() {
        when(repository.findQuotedItemsByProduct("中天", List.of("直条", "螺纹钢"), "HRB400E", 12, List.of("9米")))
                .thenReturn(List.of(
                        list(1L, 11L, "浙江钧叶", "3410").getItems().get(0),
                        list(2L, 12L, "物产中大", "3390").getItems().get(0),
                        list(3L, 13L, "浙江企坤", "3430").getItems().get(0)));
        when(supplierQuery.findActiveNormalByIds(anyCollection())).thenReturn(Map.of(
                11L, new SupplierQuery.SupplierSnapshot(11L, "SUP-011", "浙江钧叶", "钧叶"),
                12L, new SupplierQuery.SupplierSnapshot(12L, "SUP-012", "物产中大", "物产"),
                13L, new SupplierQuery.SupplierSnapshot(13L, "SUP-013", "浙江企坤", "企坤")));

        var quote = service.findLowestQuote("中天", "直条", "HRB400E", 12, "9米");

        assertThat(quote).isPresent();
        assertThat(quote.get().price()).isEqualByComparingTo("3390");
        assertThat(quote.get().supplierName()).isEqualTo("物产中大");
        assertThat(quote.get().priceStatus()).isEqualTo("NORMAL");
        assertThat(quote.get().tiedSuppliers()).hasSize(1);
        assertThat(quote.get().tiedSuppliers().get(0).shortName()).isEqualTo("物产");
    }

    @Test
    /** 同价多供应商：按有效 updatedAt DESC → supplierName ASC → supplierId ASC 选主供应商并全部透出。 */
    void lowestQuotes_tiedLowestSuppliers_sortedByUpdatedAtDescThenNameThenId() {
        LocalDateTime older = NOW.minusHours(5);
        LocalDateTime newer = NOW.minusMinutes(30);
        SupplierPriceItem itemA = list(1L, 11L, "乙公司", "中天", "直条", "HRB400E", 12, "9米",
                "3390.00", "BUNDLED", "需搭配盘螺", newer).getItems().get(0);
        SupplierPriceItem itemB = list(2L, 12L, "甲公司", "中天", "直条", "HRB400E", 12, "9米",
                "3390", "PENDING", "在途", newer).getItems().get(0);
        SupplierPriceItem itemC = list(3L, 13L, "丙公司", "中天", "直条", "HRB400E", 12, "9米",
                "3390.00", "NORMAL", null, older).getItems().get(0);
        SupplierPriceItem itemHigher = list(4L, 14L, "高价公司", "中天", "直条", "HRB400E", 12, "9米",
                "3420.00", "NORMAL", null, NOW).getItems().get(0);

        when(repository.findQuotedItems(null)).thenReturn(List.of(itemC, itemA, itemHigher, itemB));
        when(supplierQuery.findActiveNormalByIds(anyCollection())).thenReturn(Map.of(
                11L, new SupplierQuery.SupplierSnapshot(11L, "SUP-011", "乙公司", "乙"),
                12L, new SupplierQuery.SupplierSnapshot(12L, "SUP-012", "甲公司", "甲"),
                13L, new SupplierQuery.SupplierSnapshot(13L, "SUP-013", "丙公司", "丙"),
                14L, new SupplierQuery.SupplierSnapshot(14L, "SUP-014", "高价公司", "高")));

        var quotes = service.lowestQuotes(null);

        assertThat(quotes).hasSize(1);
        SupplierPriceService.BrandQuote quote = quotes.get(0);
        // itemA 与 itemB 同为 newer，但 "乙" < "甲" (Unicode 0x4E59 < 0x7532)
        assertThat(quote.supplierId()).isEqualTo(11L);
        assertThat(quote.priceStatus()).isEqualTo("BUNDLED");
        assertThat(quote.remark()).isEqualTo("需搭配盘螺");
        assertThat(quote.tiedSuppliers()).hasSize(3);
        assertThat(quote.tiedSuppliers())
                .extracting(SupplierPriceService.TiedSupplier::supplierId)
                .containsExactly(11L, 12L, 13L);
        assertThat(quote.tiedSuppliers())
                .extracting(SupplierPriceService.TiedSupplier::shortName)
                .containsExactly("乙", "甲", "丙");
        assertThat(quote.tiedSuppliers())
                .extracting(SupplierPriceService.TiedSupplier::priceStatus)
                .containsExactly("BUNDLED", "PENDING", "NORMAL");
        assertThat(quote.tiedSuppliers())
                .extracting(SupplierPriceService.TiedSupplier::remark)
                .containsExactly("需搭配盘螺", "在途", null);
    }

    @Test
    /** 严格排除 price <= 0 与 OUT_OF_STOCK（即使仓储未过滤也会在服务层兜底拦截）。 */
    void lowestQuotes_excludesZeroNegativeAndOutOfStockPrices() {
        SupplierPriceItem zero = list(1L, 11L, "零元", "0").getItems().get(0);
        SupplierPriceItem negative = list(2L, 12L, "负元", "-10").getItems().get(0);
        SupplierPriceItem outOfStock = list(3L, 13L, "无货", "中天", "直条", "HRB400E", 12, "9米",
                "3100", "OUT_OF_STOCK", null, NOW.minusHours(1)).getItems().get(0);
        SupplierPriceItem valid = list(4L, 14L, "有效报价", "3350").getItems().get(0);

        when(repository.findQuotedItems(null)).thenReturn(List.of(zero, negative, outOfStock, valid));
        when(supplierQuery.findActiveNormalByIds(anyCollection())).thenReturn(Map.of(
                14L, new SupplierQuery.SupplierSnapshot(14L, "SUP-014", "有效报价", "有效")));

        var quotes = service.lowestQuotes(null);

        assertThat(quotes).hasSize(1);
        assertThat(quotes.get(0).supplierId()).isEqualTo(14L);
        assertThat(quotes.get(0).price()).isEqualByComparingTo("3350");
    }

    @Test
    /** 默认过期 1 天即不参与最低报价：超过 24 小时排除，恰为 24 小时边界保留。 */
    void lowestQuotes_defaultOneDayExpiryExcludesStaleQuotes() {
        SupplierPriceItem expired = list(1L, 11L, "过期低价", "中天", "直条", "HRB400E", 12, "9米",
                "3100", "NORMAL", null, NOW.minusDays(1).minusSeconds(1)).getItems().get(0);
        SupplierPriceItem boundary = list(2L, 12L, "边界有效", "中天", "直条", "HRB400E", 12, "9米",
                "3360", "NORMAL", null, NOW.minusDays(1)).getItems().get(0);
        SupplierPriceItem nullTimestamp = list(3L, 13L, "无时间戳", "中天", "直条", "HRB400E", 12, "9米",
                "3000", "NORMAL", null, null).getItems().get(0);

        when(repository.findQuotedItems(null)).thenReturn(List.of(expired, boundary, nullTimestamp));
        when(supplierQuery.findActiveNormalByIds(anyCollection())).thenReturn(Map.of(
                12L, new SupplierQuery.SupplierSnapshot(12L, "SUP-012", "边界有效", "边界")));

        var quotes = service.lowestQuotes(null);

        assertThat(quotes).hasSize(1);
        assertThat(quotes.get(0).supplierId()).isEqualTo(12L);
        assertThat(quotes.get(0).price()).isEqualByComparingTo("3360");
    }

    @Test
    /** 过滤僵尸报价：供应商移除该品牌、超出供应商品牌规格白名单、对应商品停用/删除，均批量过滤无 N+1。 */
    void lowestQuotes_filtersZombieQuotesWithoutNPlusOne() {
        SupplierPriceItem droppedBrand = list(1L, 11L, "已删品牌供应商", "3100").getItems().get(0);
        SupplierPriceItem outOfWhitelist = list(2L, 12L, "不在白名单供应商", "3150").getItems().get(0);
        SupplierPriceItem disabledMaterial = list(3L, 13L, "停用商品供应商", "中天", "直条", "HRB400E", 25, "9米",
                "3120", "NORMAL", null, NOW.minusHours(1)).getItems().get(0);
        SupplierPriceItem valid = list(4L, 14L, "正常准入供应商", "3380").getItems().get(0);

        when(repository.findQuotedItems(null))
                .thenReturn(List.of(droppedBrand, outOfWhitelist, disabledMaterial, valid));
        when(supplierQuery.findActiveNormalByIds(anyCollection())).thenReturn(Map.of(
                11L, new SupplierQuery.SupplierSnapshot(11L, "SUP-011", "已删品牌供应商", "删品"),
                12L, new SupplierQuery.SupplierSnapshot(12L, "SUP-012", "不在白名单供应商", "白名"),
                13L, new SupplierQuery.SupplierSnapshot(13L, "SUP-013", "停用商品供应商", "停商"),
                14L, new SupplierQuery.SupplierSnapshot(14L, "SUP-014", "正常准入供应商", "准入")));
        when(supplierQuery.findQuoteScopesByIds(anyCollection())).thenReturn(Map.of(
                11L, new SupplierQuery.SupplierQuoteScope(Set.of("沙钢"), Map.of()),
                12L, new SupplierQuery.SupplierQuoteScope(
                        Set.of("中天"),
                        Map.of("中天", Set.of(new SupplierQuery.BrandSpecKey("螺纹钢", "HRB400E", 16, "9米")))),
                13L, new SupplierQuery.SupplierQuoteScope(Set.of("中天"), Map.of()),
                14L, new SupplierQuery.SupplierQuoteScope(
                        Set.of("中天"),
                        Map.of("中天", Set.of(new SupplierQuery.BrandSpecKey("螺纹钢", "HRB400E", 12, "9米"))))));

        var quotes = service.lowestQuotes(null);

        assertThat(quotes).hasSize(1);
        assertThat(quotes.get(0).supplierId()).isEqualTo(14L);
        assertThat(quotes.get(0).price()).isEqualByComparingTo("3380");
        // 批量查库各一次，无 N+1
        verify(supplierQuery, times(1)).findActiveNormalByIds(anyCollection());
        verify(supplierQuery, times(1)).findQuoteScopesByIds(anyCollection());
        verify(materialQuery, times(1)).findActiveProducts();
    }

    @Test
    /** 已停用供应商即使报价最低也不参与比价，自动回落到次低的正常供应商。 */
    void lowestQuotes_excludesDisabledSuppliersAndFallsBackToNextNormalSupplier() {
        when(repository.findQuotedItems(null)).thenReturn(List.of(
                list(1L, 11L, "停用低价供应商", "3100").getItems().get(0),
                list(2L, 12L, "正常供应商", "3350").getItems().get(0)));
        when(supplierQuery.findActiveNormalByIds(anyCollection())).thenReturn(Map.of(
                12L, new SupplierQuery.SupplierSnapshot(12L, "SUP-012", "正常供应商", "正常")));

        var quotes = service.lowestQuotes(null);

        assertThat(quotes).hasSize(1);
        assertThat(quotes.get(0).supplierId()).isEqualTo(12L);
        assertThat(quotes.get(0).price()).isEqualByComparingTo("3350");
        assertThat(quotes.get(0).supplierShortName()).isEqualTo("正常");
    }

    @Test
    /** 单点取最低价同样排除停用供应商；全部停用时返回空。 */
    void findLowestQuote_excludesDisabledSuppliers() {
        when(repository.findQuotedItemsByProduct("中天", List.of("直条", "螺纹钢"), "HRB400E", 12, List.of("9米")))
                .thenReturn(List.of(list(1L, 11L, "停用供应商", "3100").getItems().get(0)));
        when(supplierQuery.findActiveNormalByIds(anyCollection())).thenReturn(Map.of());

        assertThat(service.findLowestQuote("中天", "直条", "HRB400E", 12, "9米")).isEmpty();
    }

    @Test
    /** 盘螺空定尺与 "-" 在查询、分组与输出中统一归一为 "-"。 */
    void coilBlankLength_canonicalizesAcrossQueryAndLowestQuotes() {
        SupplierPriceItem legacyBlank = list(1L, 11L, "老数据供应商", "中天", "盘螺", "HRB400E", 8, "",
                "3420", "NORMAL", null, NOW.minusHours(1)).getItems().get(0);
        SupplierPriceItem canonicalDash = list(2L, 12L, "新数据供应商", "中天", "盘螺", "HRB400E", 8, "-",
                "3400", "NORMAL", null, NOW.minusHours(1)).getItems().get(0);

        when(repository.findQuotedItems("中天")).thenReturn(List.of(legacyBlank, canonicalDash));
        when(supplierQuery.findActiveNormalByIds(anyCollection())).thenReturn(Map.of(
                11L, new SupplierQuery.SupplierSnapshot(11L, "SUP-011", "老数据供应商", "老"),
                12L, new SupplierQuery.SupplierSnapshot(12L, "SUP-012", "新数据供应商", "新")));

        var quotes = service.lowestQuotes("中天");

        assertThat(quotes).hasSize(1);
        assertThat(quotes.get(0).length()).isEqualTo("-");
        assertThat(quotes.get(0).supplierId()).isEqualTo(12L);
        assertThat(quotes.get(0).price()).isEqualByComparingTo("3400");

        when(repository.findQuotedItemsByProduct("中天", List.of("盘螺"), "HRB400E", 8, List.of("-", "")))
                .thenReturn(List.of(legacyBlank));
        var single = service.findLowestQuote("中天", "盘螺", "HRB400E", 8, "");
        assertThat(single).isPresent();
        assertThat(single.get().price()).isEqualByComparingTo("3420");
    }

    @Test
    /** 批量取价带上供应商简称：报单比价的「简称」列要简称，不是几十字的长全称。 */
    void lowestQuotes_includesSupplierShortNameFromMasterData() {
        when(repository.findQuotedItems(null)).thenReturn(List.of(
                list("浙江企坤集团有限公司（融诚支付）", "3390").getItems().get(0)));
        when(supplierQuery.findActiveNormalByIds(anyCollection())).thenReturn(Map.of(
                11L, new SupplierQuery.SupplierSnapshot(
                        11L, "SUP-011", "浙江企坤集团有限公司（融诚支付）", "企坤融诚")));

        var quotes = service.lowestQuotes(null);

        assertThat(quotes).hasSize(1);
        assertThat(quotes.get(0).supplierShortName()).isEqualTo("企坤融诚");
        assertThat(quotes.get(0).supplierName()).isEqualTo("浙江企坤集团有限公司（融诚支付）");
    }

    @Test
    /** 正常供应商简称为空时返回 null，让前端回退全称，不显示空白。 */
    void lowestQuotes_supplierShortNameIsNullWhenShortNameBlank() {
        when(repository.findQuotedItems(null)).thenReturn(List.of(
                list("浙江铁都钢材有限公司", "3410").getItems().get(0)));
        when(supplierQuery.findActiveNormalByIds(anyCollection())).thenReturn(Map.of(
                11L, new SupplierQuery.SupplierSnapshot(
                        11L, "SUP-011", "浙江铁都钢材有限公司", "   ")));

        var quotes = service.lowestQuotes(null);

        assertThat(quotes).hasSize(1);
        assertThat(quotes.get(0).supplierShortName()).isNull();
        assertThat(quotes.get(0).supplierName()).isEqualTo("浙江铁都钢材有限公司");
    }

    @Test
    /** 一条报价都没有时返回空，而不是 0 元。 */
    void findLowestQuote_returnsEmptyWhenNobodyQuoted() {
        when(repository.findQuotedItemsByProduct(any(), any(), any(), any(), any()))
                .thenReturn(List.of());

        assertThat(service.findLowestQuote("中天", "直条", "HRB400E", 12, "9米")).isEmpty();
    }

    @Test
    /** 同品牌同供应商重复接入返回 409，且不写库。 */
    void addColumn_rejectsDuplicateSupplierInSameBrand() {
        when(supplierQuery.findActiveNormalById(11L)).thenReturn(Optional.of(
                new SupplierQuery.SupplierSnapshot(11L, "SUP-011", "物产中大", "物产中大")));
        when(repository.findBySupplierIdAndBrandNameAndDeletedFlagFalse(11L, "中天"))
                .thenReturn(Optional.of(list("物产中大", "3390")));

        assertThatThrownBy(() -> service.addColumn(new SupplierPriceListRequests.AddColumn(
                "中天", 11L, LocalDate.of(2026, 10, 22), null, null)))
                .isInstanceOf(BusinessException.class);
        verify(repository, never()).save(any());
    }

    @Test
    /** 版本不符返回 409：后保存的人不得静默覆盖他人刚录入的价。 */
    void saveItems_rejectsStaleVersion() {
        SupplierPriceList existing = list("物产中大", "3390");
        when(repository.findByIdAndDeletedFlagFalse(1L)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.saveItems(1L, new SupplierPriceListRequests.SaveItems(
                99L, List.of(new SupplierPriceListRequests.Item(
                        "直条", "HRB400E", 12, "9米", new BigDecimal("3398"), null, null)))))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    /** 省略未填价条目能删除旧行；显式传 price=null 仅允许 OUT_OF_STOCK，其它状态拒绝 422。 */
    void saveItems_threeStateOutOfStockAndNullPriceValidation() {
        SupplierPriceList existing = list("物产中大", "3390");
        when(repository.findByIdAndDeletedFlagFalse(1L)).thenReturn(Optional.of(existing));
        when(repository.saveAndFlush(existing)).thenReturn(existing);
        when(idGenerator.nextId()).thenReturn(202L);

        // price=null + NORMAL -> 422
        assertThatThrownBy(() -> service.saveItems(1L, new SupplierPriceListRequests.SaveItems(
                3L, List.of(new SupplierPriceListRequests.Item(
                        "直条", "HRB400E", 12, "9米", null, "NORMAL", null)))))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));

        // price=null + OUT_OF_STOCK -> 允许落库
        service.saveItems(1L, new SupplierPriceListRequests.SaveItems(
                3L, List.of(new SupplierPriceListRequests.Item(
                        "盘螺", "HRB400E", 8, "", null, "OUT_OF_STOCK", "暂缺"))));
        assertThat(existing.getItems()).singleElement().satisfies(item -> {
            assertThat(item.getPrice()).isNull();
            assertThat(item.getPriceStatus()).isEqualTo("OUT_OF_STOCK");
            assertThat(item.getLength()).isEqualTo("-");
            assertThat(item.getRemark()).isEqualTo("暂缺");
        });

        // 空数组删除全部条目
        SupplierPriceGridResponse.Column column = service.saveItems(1L,
                new SupplierPriceListRequests.SaveItems(3L, List.of()));
        assertThat(existing.getItems()).isEmpty();
        assertThat(column.listId()).isEqualTo(1L);
    }

    @Test
    /** 仅因前后插删行导致 sortOrder 偏移时，未改动条目的 updatedAt 不得被刷新。 */
    void saveItems_preservesUpdatedAtOnSortOrderOnlyShiftAndUpdatesOnContentChange() {
        LocalDateTime twoDaysAgo = NOW.minusDays(2);
        SupplierPriceList existing = list(1L, 11L, "物产中大", "中天", "直条", "HRB400E", 12, "9米",
                "3390.00", "NORMAL", "原备注", twoDaysAgo);
        existing.getItems().get(0).setSortOrder(0);
        when(repository.findByIdAndDeletedFlagFalse(1L)).thenReturn(Optional.of(existing));
        when(repository.saveAndFlush(existing)).thenReturn(existing);
        when(idGenerator.nextId()).thenReturn(202L);

        // 在前面插入新行（导致 12mm 行 sortOrder 从 0 变为 1），但 12mm 价格(3390 与 3390.00 数值相等)/状态/备注未变
        service.saveItems(1L, new SupplierPriceListRequests.SaveItems(3L, List.of(
                new SupplierPriceListRequests.Item("直条", "HRB400E", 14, "9米",
                        new BigDecimal("3410"), "NORMAL", null),
                new SupplierPriceListRequests.Item("直条", "HRB400E", 12, "9米",
                        new BigDecimal("3390"), "NORMAL", "原备注"))));

        SupplierPriceItem unchanged = existing.getItems().stream()
                .filter(i -> i.getSpec() == 12)
                .findFirst()
                .orElseThrow();
        SupplierPriceItem inserted = existing.getItems().stream()
                .filter(i -> i.getSpec() == 14)
                .findFirst()
                .orElseThrow();
        assertThat(unchanged.getSortOrder()).isEqualTo(1);
        assertThat(unchanged.getUpdatedAt()).isEqualTo(twoDaysAgo);
        assertThat(inserted.getUpdatedAt()).isEqualTo(NOW);

        // 真正改价时才刷新 updatedAt
        service.saveItems(1L, new SupplierPriceListRequests.SaveItems(3L, List.of(
                new SupplierPriceListRequests.Item("直条", "HRB400E", 14, "9米",
                        new BigDecimal("3410"), "NORMAL", null),
                new SupplierPriceListRequests.Item("直条", "HRB400E", 12, "9米",
                        new BigDecimal("3405"), "NORMAL", "原备注"))));
        assertThat(unchanged.getUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    /** 数据库备注为 null、REST 传空串 ""（或反之）视为等价空备注，不得误刷 item.updatedAt。 */
    void saveItems_emptyAndNullRemarkEquivalenceDoesNotBumpUpdatedAt() {
        LocalDateTime twoDaysAgo = NOW.minusDays(2);
        SupplierPriceList existing = list(1L, 11L, "物产中大", "中天", "直条", "HRB400E", 12, "9米",
                "3390.00", "NORMAL", null, twoDaysAgo);
        when(repository.findByIdAndDeletedFlagFalse(1L)).thenReturn(Optional.of(existing));
        when(repository.saveAndFlush(existing)).thenReturn(existing);

        service.saveItems(1L, new SupplierPriceListRequests.SaveItems(3L, List.of(
                new SupplierPriceListRequests.Item("直条", "HRB400E", 12, "9米",
                        new BigDecimal("3390.00"), "NORMAL", ""))));

        SupplierPriceItem item = existing.getItems().get(0);
        assertThat(item.getUpdatedAt()).isEqualTo(twoDaysAgo);
        assertThat(item.getRemark()).isNull();

        // 若历史库行是 ""、REST 传 null 同样视为无变化
        item.setRemark("");
        service.saveItems(1L, new SupplierPriceListRequests.SaveItems(3L, List.of(
                new SupplierPriceListRequests.Item("直条", "HRB400E", 12, "9米",
                        new BigDecimal("3390.00"), "NORMAL", null))));
        assertThat(item.getUpdatedAt()).isEqualTo(twoDaysAgo);
    }

    @Test
    /** 同规格再次保存走「就地更新」，不新增条目。 */
    void saveItems_updatesExistingItemsInPlace() {
        SupplierPriceList existing = list("物产中大", "3390");
        when(repository.findByIdAndDeletedFlagFalse(1L)).thenReturn(Optional.of(existing));
        when(repository.saveAndFlush(existing)).thenReturn(existing);

        service.saveItems(1L, new SupplierPriceListRequests.SaveItems(3L, List.of(
                new SupplierPriceListRequests.Item("直条", "HRB400E", 12, "9米",
                        new BigDecimal("3398"), null, null),
                new SupplierPriceListRequests.Item("直条", "HRB400E", 12, "12米",
                        new BigDecimal("3410"), null, null))));

        assertThat(existing.getItems()).hasSize(2);
        assertThat(existing.getItems())
                .filteredOn(item -> "9米".equals(item.getLength()))
                .singleElement()
                .satisfies(item -> {
                    assertThat(item.getId()).isEqualTo(101L);
                    assertThat(item.getPrice()).isEqualByComparingTo("3398");
                });
        assertThat(existing.getItems())
                .filteredOn(item -> "12米".equals(item.getLength()))
                .hasSize(1);
    }

    @Test
    /** 保存成功后必须返回 flush 后的新版本号。 */
    void saveItems_returnsVersionAfterFlush() {
        SupplierPriceList existing = list("物产中大", "3390");
        when(repository.findByIdAndDeletedFlagFalse(1L)).thenReturn(Optional.of(existing));
        when(repository.saveAndFlush(existing)).thenAnswer(invocation -> {
            existing.setVersion(existing.getVersion() + 1);
            return existing;
        });

        SupplierPriceGridResponse.Column column = service.saveItems(1L,
                new SupplierPriceListRequests.SaveItems(3L, List.of()));

        assertThat(column.version()).isEqualTo(4L);
    }

    @Test
    /** 实时协作房间活跃时拒绝 REST 整列写（409 COLLAB_ACTIVE），避免两写者互相覆盖。 */
    void saveItems_rejects409CollabActiveWhenRoomIsActive() {
        CollabActiveGuard guard = mock(CollabActiveGuard.class);
        service.setCollabActiveGuard(guard);
        doThrow(new BusinessException(ErrorCode.COLLAB_ACTIVE, "正在实时协作中"))
                .when(guard).assertNotActive("supplier-price-list:1");

        assertThatThrownBy(() -> service.saveItems(1L,
                new SupplierPriceListRequests.SaveItems(3L, List.of())))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.COLLAB_ACTIVE));
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    /** 新建/删除价格表列时向协作边车广播结构变更事件。 */
    void addAndRemoveColumn_notifyCollabStructure() {
        CollabStructureNotifier notifier = mock(CollabStructureNotifier.class);
        service.setCollabStructureNotifier(notifier);
        when(supplierQuery.findActiveNormalById(11L)).thenReturn(Optional.of(
                new SupplierQuery.SupplierSnapshot(11L, "SUP-011", "物产中大", "物产")));
        when(repository.findBySupplierIdAndBrandNameAndDeletedFlagFalse(11L, "中天"))
                .thenReturn(Optional.empty());
        when(idGenerator.nextId()).thenReturn(9001L);

        service.addColumn(new SupplierPriceListRequests.AddColumn(
                "中天", 11L, LocalDate.of(2026, 10, 22), null, null));
        verify(notifier).notifyChanged("supplier-price-list:9001", "list-created", "9001");

        SupplierPriceList existing = list(9001L, 11L, "物产中大", "3390");
        when(repository.findByIdAndDeletedFlagFalse(9001L)).thenReturn(Optional.of(existing));
        service.removeColumn(9001L);
        verify(notifier).notifyChanged("supplier-price-list:9001", "list-deleted", "9001");
    }

    private static SupplierPriceListRepository.QuotedSupplierCount quotedCount(
            Long supplierId, Long count) {
        return new SupplierPriceListRepository.QuotedSupplierCount() {
            @Override
            public Long getSupplierId() {
                return supplierId;
            }

            @Override
            public Long getQuotedItemCount() {
                return count;
            }
        };
    }

    @Test
    /** 已有报价供应商查询只返回启用正常且条目数大于 0 的供应商，排除停用/已删与零条记录。 */
    void quotedSuppliers_returnsActiveNormalSuppliersWithPositiveCountsOnly() {
        when(repository.findQuotedSupplierCounts()).thenReturn(List.of(
                quotedCount(11L, 12L),
                quotedCount(12L, 5L),
                quotedCount(13L, 0L),
                quotedCount(null, 3L)));
        when(supplierQuery.findActiveNormalByIds(anyCollection())).thenReturn(Map.of(
                11L, new SupplierQuery.SupplierSnapshot(11L, "SUP-011", "浙江铁都", "铁都"),
                13L, new SupplierQuery.SupplierSnapshot(13L, "SUP-013", "浙江企坤", "企坤")));

        List<QuotedSupplierResponse> result = service.quotedSuppliers();

        assertThat(result).containsExactly(new QuotedSupplierResponse(11L, 12L));
    }

    @Test
    /** 全库尚无报价条目时直接返回空集合，不额外回查供应商主数据。 */
    void quotedSuppliers_returnsEmptyWithoutQueryingSuppliersWhenNoQuotedItems() {
        when(repository.findQuotedSupplierCounts()).thenReturn(List.of());

        assertThat(service.quotedSuppliers()).isEmpty();
        verify(supplierQuery, never()).findActiveNormalByIds(anyCollection());
    }
}
