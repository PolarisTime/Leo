package com.leo.erp.market.supplierprice.service;

import com.leo.erp.common.persistence.JpaAuditConfig;
import com.leo.erp.common.support.SnowflakeIdGenerator;
import com.leo.erp.market.lengthpremium.service.LengthPremiumService;
import com.leo.erp.market.quotation.domain.entity.QuoteProjectBrand;
import com.leo.erp.market.quotation.domain.entity.QuoteProjectConfig;
import com.leo.erp.market.quotation.repository.QuoteProjectConfigRepository;
import com.leo.erp.market.quotation.repository.QuoteSheetRepository;
import com.leo.erp.market.quotation.service.QuoteSheetStore;
import com.leo.erp.market.quotation.web.dto.QuoteSheetRequest;
import com.leo.erp.market.quotation.web.dto.QuoteSheetResponse;
import com.leo.erp.market.supplierprice.SupplierPriceProperties;
import com.leo.erp.market.supplierprice.domain.entity.SupplierPriceItem;
import com.leo.erp.market.supplierprice.domain.entity.SupplierPriceList;
import com.leo.erp.market.supplierprice.repository.SupplierBasePriceRuleRepository;
import com.leo.erp.market.supplierprice.repository.SupplierPriceListRepository;
import com.leo.erp.market.supplierprice.web.dto.SupplierBasePriceRuleRequest;
import com.leo.erp.market.supplierprice.web.dto.SupplierBasePriceRuleResponse;
import com.leo.erp.market.supplierprice.web.dto.SupplierPriceListRequests;
import com.leo.erp.master.api.MaterialQuery;
import com.leo.erp.master.api.ProjectQuery;
import com.leo.erp.master.api.SupplierQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * 真实 PostgreSQL 回归（设置 {@code LEO_TEST_POSTGRES=true} 执行）：
 * <ul>
 *   <li>{@code findQuotedSupplierCounts} 原生 SQL 严格排除 {@code price <= 0}、{@code OUT_OF_STOCK}、停用/软删供应商；</li>
 *   <li>{@code mk_supplier_price_item} 支持空格无货（{@code price IS NULL AND price_status = 'OUT_OF_STOCK'}）；</li>
 *   <li>{@code saveItems} 仅在内容变更时更新 {@code updated_at}，{@code sort_order} 位移不污染时间；</li>
 *   <li>V227 跨品类同 {@code (material, spec, length)} 基价规则不撞唯一索引，且支持非基价 {@code delta = 0}；</li>
 *   <li>V228 报单 {@code locked_freight} 锁定固化、锁定期间抗改运费、解锁清空。</li>
 * </ul>
 */
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false",
        "spring.jpa.show-sql=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "LEO_TEST_POSTGRES", matches = "true")
@Import({
        SupplierPriceService.class,
        SupplierBasePriceRuleStore.class,
        SupplierBasePriceRuleService.class,
        QuoteSheetStore.class,
        LengthPremiumService.class,
        JpaAuditConfig.class,
        MarketFixesPostgresTest.StubConfig.class
})
class MarketFixesPostgresTest {

    private static final long ACTIVE_SUPPLIER_ID = 940000000000000101L;
    private static final long DISABLED_SUPPLIER_ID = 940000000000000102L;
    private static final long LIST_ACTIVE_ID = 940000000000000201L;
    private static final long LIST_DISABLED_ID = 940000000000000202L;
    private static final long PROJECT_ID = 940000000000000301L;
    private static final long CONFIG_ID = 940000000000000302L;
    private static final long CONFIG_BRAND_ID = 940000000000000303L;
    private static final String TEST_BRAND = "PG测试品牌";

    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final LocalDateTime FIXED_NOW = LocalDateTime.of(2026, 12, 25, 16, 0, 0);

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SupplierPriceListRepository priceListRepository;

    @Autowired
    private SupplierPriceService supplierPriceService;

    @Autowired
    private SupplierBasePriceRuleService basePriceRuleService;

    @Autowired
    private SupplierBasePriceRuleRepository basePriceRuleRepository;

    @Autowired
    private QuoteSheetStore quoteSheetStore;

    @Autowired
    private QuoteSheetRepository quoteSheetRepository;

    @Autowired
    private QuoteProjectConfigRepository quoteProjectConfigRepository;

    @Autowired
    private SupplierQuery supplierQuery;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Long createdSheetId;

    @AfterEach
    void cleanup() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            if (createdSheetId != null && quoteSheetRepository.existsById(createdSheetId)) {
                quoteSheetRepository.deleteById(createdSheetId);
                createdSheetId = null;
            }
            if (quoteProjectConfigRepository.existsById(CONFIG_ID)) {
                quoteProjectConfigRepository.deleteById(CONFIG_ID);
            }
            jdbc.update("DELETE FROM public.mk_supplier_base_price_rule WHERE supplier_id IN (?, ?)",
                    ACTIVE_SUPPLIER_ID, DISABLED_SUPPLIER_ID);
            jdbc.update("DELETE FROM public.mk_supplier_price_item WHERE list_id IN (?, ?)",
                    LIST_ACTIVE_ID, LIST_DISABLED_ID);
            jdbc.update("DELETE FROM public.mk_supplier_price_list WHERE id IN (?, ?)",
                    LIST_ACTIVE_ID, LIST_DISABLED_ID);
            jdbc.update("DELETE FROM public.md_supplier WHERE id IN (?, ?)",
                    ACTIVE_SUPPLIER_ID, DISABLED_SUPPLIER_ID);
        });
    }

    private void insertSuppliers() {
        jdbc.update("""
                INSERT INTO public.md_supplier
                  (id, supplier_code, supplier_name, short_name, status, version, deleted_flag,
                   created_by, created_name, created_at)
                VALUES (?, 'PG-SUP-1', 'PG正常供应商', 'PG正常', 'NORMAL', 0, false, 0, 'test', now()),
                       (?, 'PG-SUP-2', 'PG停用供应商', 'PG停用', 'DISABLED', 0, false, 0, 'test', now())
                """, ACTIVE_SUPPLIER_ID, DISABLED_SUPPLIER_ID);
    }

    private void insertList(long listId, long supplierId, String supplierName) {
        jdbc.update("""
                INSERT INTO public.mk_supplier_price_list
                  (id, supplier_id, supplier_name, brand_name, released_at, effective_from, quoted_on,
                   status, version, deleted_flag, created_by, created_name, created_at, updated_at)
                VALUES (?, ?, ?, ?, now(), CURRENT_DATE, CURRENT_DATE,
                        'ACTIVE', 0, false, 0, 'test', now(), now())
                """, listId, supplierId, supplierName, TEST_BRAND);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void quotedSupplierCounts_excludesZeroPriceOutOfStockAndDisabledSuppliers_andBlankOutOfStockPersists() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            insertSuppliers();
            insertList(LIST_ACTIVE_ID, ACTIVE_SUPPLIER_ID, "PG正常供应商");
            insertList(LIST_DISABLED_ID, DISABLED_SUPPLIER_ID, "PG停用供应商");
            // 停用供应商报一个有效正价 -> 必须被原生 SQL 排除
            jdbc.update("""
                    INSERT INTO public.mk_supplier_price_item
                      (id, list_id, category, material, spec, length, price, price_status, sort_order, updated_at)
                    VALUES (940000000000000501, ?, '直条', 'HRB400E', 12, '9米', 3200.00, 'NORMAL', 0, now())
                    """, LIST_DISABLED_ID);
        });

        // 正常供应商写入：1 条有效正价、1 条 0 元、1 条有价无货、1 条空格无货（price=null + OUT_OF_STOCK）
        supplierPriceService.saveItems(LIST_ACTIVE_ID, new SupplierPriceListRequests.SaveItems(0L, List.of(
                new SupplierPriceListRequests.Item("直条", "HRB400E", 12, "9米",
                        new BigDecimal("3350.00"), "NORMAL", null),
                new SupplierPriceListRequests.Item("直条", "HRB400E", 14, "9米",
                        BigDecimal.ZERO, "NORMAL", null),
                new SupplierPriceListRequests.Item("直条", "HRB400E", 16, "9米",
                        new BigDecimal("3360.00"), "OUT_OF_STOCK", null),
                new SupplierPriceListRequests.Item("盘螺", "HRB400E", 8, "",
                        null, "OUT_OF_STOCK", "暂缺"))));

        // 原生 SQL 聚合仅计入正常供应商的 1 条有效正价（排除 0 元、有价无货、空格无货与停用供应商）
        List<SupplierPriceListRepository.QuotedSupplierCount> counts =
                priceListRepository.findQuotedSupplierCounts().stream()
                        .filter(c -> c.getSupplierId().equals(ACTIVE_SUPPLIER_ID)
                                || c.getSupplierId().equals(DISABLED_SUPPLIER_ID))
                        .toList();
        assertThat(counts).hasSize(1);
        assertThat(counts.get(0).getSupplierId()).isEqualTo(ACTIVE_SUPPLIER_ID);
        assertThat(counts.get(0).getQuotedItemCount()).isEqualTo(1L);

        // 空格无货条目确实落库为 price IS NULL + OUT_OF_STOCK 且盘螺空定尺归一为 "-"
        String blankOosStatus = jdbc.queryForObject("""
                SELECT price_status FROM public.mk_supplier_price_item
                 WHERE list_id = ? AND category = '盘螺' AND length = '-' AND price IS NULL
                """, String.class, LIST_ACTIVE_ID);
        assertThat(blankOosStatus).isEqualTo("OUT_OF_STOCK");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void saveItems_preservesUpdatedAtOnSortOrderOnlyShiftInPostgres() {
        LocalDateTime oldTime = LocalDateTime.of(2026, 12, 20, 10, 0, 0);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            insertSuppliers();
            insertList(LIST_ACTIVE_ID, ACTIVE_SUPPLIER_ID, "PG正常供应商");
            jdbc.update("""
                    INSERT INTO public.mk_supplier_price_item
                      (id, list_id, category, material, spec, length, price, price_status, sort_order, updated_at)
                    VALUES (940000000000000511, ?, '直条', 'HRB400E', 12, '9米', 3350.00, 'NORMAL', 0, ?)
                    """, LIST_ACTIVE_ID, oldTime);
        });

        // 在前面插入新行导致旧行 sort_order 0 -> 1，但旧行价格/状态/备注未变
        supplierPriceService.saveItems(LIST_ACTIVE_ID, new SupplierPriceListRequests.SaveItems(0L, List.of(
                new SupplierPriceListRequests.Item("直条", "HRB400E", 14, "9米",
                        new BigDecimal("3400.00"), "NORMAL", null),
                new SupplierPriceListRequests.Item("直条", "HRB400E", 12, "9米",
                        new BigDecimal("3350"), "NORMAL", null))));

        LocalDateTime persistedOldItemTime = jdbc.queryForObject("""
                SELECT updated_at FROM public.mk_supplier_price_item
                 WHERE list_id = ? AND spec = 12
                """, LocalDateTime.class, LIST_ACTIVE_ID);
        Integer persistedOldSortOrder = jdbc.queryForObject("""
                SELECT sort_order FROM public.mk_supplier_price_item
                 WHERE list_id = ? AND spec = 12
                """, Integer.class, LIST_ACTIVE_ID);
        assertThat(persistedOldSortOrder).isEqualTo(1);
        assertThat(persistedOldItemTime).isEqualTo(oldTime);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void v227_basePriceRuleAllowsSameSpecAcrossCategoriesAndZeroDelta() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> insertSuppliers());
        when(supplierQuery.findActiveNormalById(ACTIVE_SUPPLIER_ID)).thenReturn(Optional.of(
                new SupplierQuery.SupplierSnapshot(ACTIVE_SUPPLIER_ID, "PG-SUP-1", "PG正常供应商", "PG正常")));

        SupplierBasePriceRuleRequest request = new SupplierBasePriceRuleRequest(
                ACTIVE_SUPPLIER_ID,
                TEST_BRAND,
                new SupplierBasePriceRuleRequest.ProductKey("直条", "HRB400E", 18, "9米"),
                List.of(
                        new SupplierBasePriceRuleRequest.Item("直条", "HRB400E", 18, "9米", new BigDecimal("0.00")),
                        new SupplierBasePriceRuleRequest.Item("直条", "HRB400E", 20, "9米", new BigDecimal("0.00")),
                        new SupplierBasePriceRuleRequest.Item("圆钢", "HRB400E", 18, "9米", new BigDecimal("60.00")),
                        new SupplierBasePriceRuleRequest.Item("盘螺", "HRB400E", 8, "", new BigDecimal("150.00"))));

        SupplierBasePriceRuleResponse saved = basePriceRuleService.save(request, 0L);

        assertThat(saved.version()).isEqualTo(1L);
        assertThat(saved.items()).hasSize(4);
        assertThat(basePriceRuleRepository
                .findBySupplierIdAndBrandNameAndDeletedFlagFalseOrderByCategoryAscMaterialAscSpecAscLengthAsc(
                        ACTIVE_SUPPLIER_ID, TEST_BRAND))
                .hasSize(4);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void v228_quoteSheetLockedFreightPersistsOnLockAndClearsOnUnlock() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            QuoteProjectConfig config = new QuoteProjectConfig();
            config.setId(CONFIG_ID);
            config.setProjectId(PROJECT_ID);
            config.setLengthPremium(new BigDecimal("30.00"));
            config.setHrb400eFallback(false);
            config.setCreatedBy(0L);
            config.setCreatedName("test");
            config.setCreatedAt(FIXED_NOW);
            QuoteProjectBrand brand = new QuoteProjectBrand();
            brand.setId(CONFIG_BRAND_ID);
            brand.setConfig(config);
            brand.setBrandName(TEST_BRAND);
            brand.setFreight(new BigDecimal("32.50"));
            brand.setSortOrder(0);
            config.getBrands().add(brand);
            quoteProjectConfigRepository.saveAndFlush(config);
        });

        QuoteSheetResponse created = quoteSheetStore.create(new QuoteSheetRequest(
                "PG锁运费测试单", PROJECT_ID, "测试项目",
                LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 25), "9:30 上午",
                new BigDecimal("30.00"), false, false, "QUOTING", null,
                List.of(new QuoteSheetRequest.BrandRequest(TEST_BRAND, new BigDecimal("32.50"), 0)),
                List.of(new QuoteSheetRequest.ItemRequest("直条", "HRB400E", 12, "9米", BigDecimal.TEN, List.of()))));
        createdSheetId = created.id();
        assertThat(created.lockedFreight()).isNull();

        // 锁定 -> 固化 32.50 到 mk_quote_sheet.locked_freight
        QuoteSheetResponse locked = quoteSheetStore.update(createdSheetId, new QuoteSheetRequest(
                "PG锁运费测试单", PROJECT_ID, "测试项目",
                LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 25), "9:30 上午",
                new BigDecimal("30.00"), false, true, "QUOTING", null, null, null), created.version());
        assertThat(locked.lockedFreight()).isEqualByComparingTo("32.50");
        BigDecimal dbLockedFreight = jdbc.queryForObject(
                "SELECT locked_freight FROM public.mk_quote_sheet WHERE id = ?",
                BigDecimal.class, createdSheetId);
        assertThat(dbLockedFreight).isEqualByComparingTo("32.50");

        // 解锁 -> 清空 locked_freight = NULL
        QuoteSheetResponse unlocked = quoteSheetStore.update(createdSheetId, new QuoteSheetRequest(
                "PG锁运费测试单", PROJECT_ID, "测试项目",
                LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 25), "9:30 上午",
                new BigDecimal("30.00"), false, false, "QUOTING", null, null, null),
                quoteSheetStore.currentVersion(createdSheetId));
        assertThat(unlocked.lockedFreight()).isNull();
        BigDecimal dbAfterUnlock = jdbc.queryForObject(
                "SELECT locked_freight FROM public.mk_quote_sheet WHERE id = ?",
                BigDecimal.class, createdSheetId);
        assertThat(dbAfterUnlock).isNull();
    }

    @TestConfiguration
    static class StubConfig {

        private final AtomicLong idSeq = new AtomicLong(940000000000000600L);

        @Bean
        SnowflakeIdGenerator snowflakeIdGenerator() {
            SnowflakeIdGenerator generator = Mockito.mock(SnowflakeIdGenerator.class);
            when(generator.nextId()).thenAnswer(invocation -> idSeq.getAndIncrement());
            return generator;
        }

        @Bean
        SupplierQuery supplierQuery() {
            return Mockito.mock(SupplierQuery.class);
        }

        @Bean
        MaterialQuery materialQuery() {
            return Mockito.mock(MaterialQuery.class);
        }

        @Bean
        ProjectQuery projectQuery() {
            ProjectQuery query = Mockito.mock(ProjectQuery.class);
            when(query.findActiveById(anyLong())).thenReturn(Optional.empty());
            when(query.findQuoteSettingsById(anyLong())).thenReturn(Optional.empty());
            return query;
        }

        @Bean
        SupplierPriceProperties supplierPriceProperties() {
            return new SupplierPriceProperties();
        }

        @Bean
        Clock clock() {
            return Clock.fixed(FIXED_NOW.atZone(SHANGHAI).toInstant(), SHANGHAI);
        }
    }
}
