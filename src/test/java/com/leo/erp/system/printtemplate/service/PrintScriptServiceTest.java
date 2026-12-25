package com.leo.erp.system.printtemplate.service;

import com.leo.erp.system.printtemplate.repository.PrintTemplateRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PrintScriptService.groupItemsForPdf 分组行构建测试。
 */
@ExtendWith(MockitoExtension.class)
class PrintScriptServiceTest {

    @Mock
    private PrintTemplateRepository templateRepository;

    @Mock
    private PrintRecordDataProvider dataProvider;

    @Mock
    private PrintRecordEnricher recordEnricher;

    @Mock
    private PrintRecordLayoutPreparer layoutPreparer;

    @Mock
    private PrintLayoutLodopRenderer layoutLodopRenderer;

    @Mock
    private PrintRuntimeProperties runtimeProperties;

    @Mock
    private PrintRecordAuthorization recordAuthorization;

    @Mock
    private PrintSpecLengthResolver specLengthResolver;

    @Mock
    private PrintChargeRowPreparer chargeRowPreparer;

    @InjectMocks
    private PrintScriptService service;

    private Map<String, String> detail(String sourceNo, String customer, String project, String quantity, String weight, String plate) {
        Map<String, String> item = new LinkedHashMap<>();
        item.put("sourceNo", sourceNo);
        item.put("customerName", customer);
        item.put("projectName", project);
        item.put("quantity", quantity);
        item.put("weightTon", weight);
        item.put("vehiclePlate", plate);
        return item;
    }

    @Test
    void groupItemsForPdf_shouldBuildSourceAndProjectRowsWithoutSubtotals() {
        List<Map<String, String>> items = new ArrayList<>();
        // 来源单 A：两个项目分组
        items.add(detail("BIL-A", "客户甲", "项目一", "10", "1.5", "浙F12345"));
        items.add(detail("BIL-A", "客户甲", "项目一", "5", "0.8", "浙F12345"));
        items.add(detail("BIL-A", "客户甲", "项目二", "7", "2.2", "浙F12345"));
        // 来源单 B：单个项目分组
        items.add(detail("BIL-B", "客户乙", "项目三", "3", "2.0", "浙F67890"));

        List<Map<String, String>> rows = service.groupItemsForPdf(items);

        assertThat(rows).hasSize(10);

        // 来源单 A：source 头（车号去重）、project 头一、明细、project 头二、明细
        assertThat(rows.get(0)).containsEntry("isGroupHeader", "source")
                .containsEntry("sourceNo", "BIL-A")
                .containsEntry("vehiclePlate", "浙F12345")
                .containsEntry("totalQuantity", "22")
                .containsEntry("totalWeightTon", "4.5");

        assertThat(rows.get(1)).containsEntry("isGroupHeader", "project")
                .containsEntry("customerName", "客户甲")
                .containsEntry("projectName", "项目一");

        assertThat(rows.get(2)).containsEntry("index", "1");
        assertThat(rows.get(3)).containsEntry("index", "2");

        assertThat(rows.get(4)).containsEntry("isGroupHeader", "project")
                .containsEntry("projectName", "项目二");
        assertThat(rows.get(5)).containsEntry("index", "3");

        // 组间分隔行 + 来源单 B
        assertThat(rows.get(6)).containsEntry("isBlankRow", "true");
        assertThat(rows.get(7)).containsEntry("isGroupHeader", "source")
                .containsEntry("sourceNo", "BIL-B")
                .containsEntry("vehiclePlate", "浙F67890")
                .containsEntry("totalQuantity", "3");
        assertThat(rows.get(8)).containsEntry("isGroupHeader", "project")
                .containsEntry("customerName", "客户乙")
                .containsEntry("projectName", "项目三");
        assertThat(rows.get(9)).containsEntry("index", "1");
    }

    @Test
    void groupItemsForPdf_shouldHandleEmptyItems() {
        assertThat(service.groupItemsForPdf(List.of())).isEmpty();
    }

    @Test
    void groupItemsForPdf_shouldHandleMissingOptionalFields() {
        List<Map<String, String>> items = new ArrayList<>();
        Map<String, String> item = new LinkedHashMap<>();
        item.put("sourceNo", "BIL-X");
        // 缺 quantity / weightTon / vehiclePlate / customerName / projectName
        items.add(item);

        List<Map<String, String>> rows = service.groupItemsForPdf(items);

        assertThat(rows).hasSize(3);
        assertThat(rows.get(0)).containsEntry("isGroupHeader", "source")
                .containsEntry("vehiclePlate", "")
                .containsEntry("totalQuantity", "0")
                .containsEntry("totalWeightTon", "0");
        assertThat(rows.get(1)).containsEntry("isGroupHeader", "project")
                .containsEntry("customerName", "");
        assertThat(rows.get(2)).containsEntry("index", "1");
    }

    @Test
    void groupItemsForPdf_shouldMergeSameSourceWhenSourceNoBlank() {
        List<Map<String, String>> items = new ArrayList<>();
        items.add(detail("", "客户甲", "项目一", "2", "1.1", ""));
        items.add(detail("", "客户甲", "项目一", "3", "1.3", ""));

        List<Map<String, String>> rows = service.groupItemsForPdf(items);

        // 空 sourceNo 归入同一 unassigned 组，不再重复组间分隔
        assertThat(rows).hasSize(4);
        assertThat(rows.get(0)).containsEntry("isGroupHeader", "source");
        assertThat(rows.get(1)).containsEntry("isGroupHeader", "project");
        assertThat(rows.get(2)).containsEntry("index", "1");
        assertThat(rows.get(3)).containsEntry("index", "2");
        assertThat(rows).noneMatch(row -> "subtotal".equals(row.get("isGroupHeader")));
    }

    @Test
    void generateFromRecord_shouldBeReadOnlyTransactional() throws NoSuchMethodException {
        var method = PrintScriptService.class.getMethod(
                "generateFromRecord", String.class, String.class, Long.class, PrintRenderOptions.class);
        org.springframework.transaction.annotation.Transactional tx =
                method.getAnnotation(org.springframework.transaction.annotation.Transactional.class);
        assertThat(tx).isNotNull();
        assertThat(tx.readOnly()).isTrue();
    }

    @Test
    void generateFromRecord_shouldDeduplicateChargeItemQueriesAndHoistSpecLengthLookup() {
        com.leo.erp.system.printtemplate.domain.entity.PrintTemplate template =
                new com.leo.erp.system.printtemplate.domain.entity.PrintTemplate();
        template.setId(10L);
        template.setStatus("ACTIVE");
        template.setBillType("sales-order");
        template.setTemplateType("COORD");
        template.setTemplateName("销售订单A5");
        template.setTemplateHtml("{{chargeName}} {{chargeAmount}}");

        org.springframework.jdbc.core.JdbcTemplate jdbc = org.mockito.Mockito.mock(
                org.springframework.jdbc.core.JdbcTemplate.class);
        PrintRuntimeProperties realRuntime = new PrintRuntimeProperties(new com.fasterxml.jackson.databind.ObjectMapper());
        PrintRecordFieldFormatter formatter = new PrintRecordFieldFormatter(realRuntime);
        PrintRecordEnricher realEnricher = new PrintRecordEnricher(jdbc, formatter, realRuntime);
        PrintChargeRowPreparer realChargePreparer = new PrintChargeRowPreparer(jdbc);
        PrintRecordLayoutPreparer realLayout = new PrintRecordLayoutPreparer(formatter, realRuntime);

        java.util.concurrent.atomic.AtomicInteger suffixCatalogCalls = new java.util.concurrent.atomic.AtomicInteger();
        com.leo.erp.common.api.LengthSpecCatalog countingCatalog = new com.leo.erp.common.api.LengthSpecCatalog() {
            @Override
            public java.util.Set<String> activeLengthNames() {
                return java.util.Set.of("9米", "12米");
            }

            @Override
            public Map<String, String> activeSpecSuffixMap() {
                suffixCatalogCalls.incrementAndGet();
                return Map.of("12米", "*12");
            }
        };
        PrintSpecLengthResolver realSpecResolver = new PrintSpecLengthResolver(countingCatalog);

        org.mockito.Mockito.when(templateRepository.findByIdAndDeletedFlagFalse(10L))
                .thenReturn(java.util.Optional.of(template));
        Map<String, String> data = new java.util.HashMap<>();
        data.put("id", "42");
        data.put("orderNo", "SO-42");
        List<Map<String, String>> rawItems = List.of(
                new java.util.HashMap<>(Map.of("id", "1", "brand", "中天", "spec", "16", "length", "12米", "quantity", "1")),
                new java.util.HashMap<>(Map.of("id", "2", "brand", "永钢", "spec", "18", "length", "12米", "quantity", "2")),
                new java.util.HashMap<>(Map.of("id", "3", "brand", "沙钢", "spec", "20", "length", "9米", "quantity", "3"))
        );
        org.mockito.Mockito.when(dataProvider.loadRecord("sales-order", 42L))
                .thenReturn(new PrintRecordData(data, rawItems));
        org.mockito.Mockito.when(jdbc.queryForList(
                        org.mockito.ArgumentMatchers.contains("bd_document_charge_item"),
                        org.mockito.ArgumentMatchers.any(Object[].class)))
                .thenReturn(List.of(
                        Map.of("charge_name", "运费", "amount", new java.math.BigDecimal("1000.00")),
                        Map.of("charge_name", "吊装费", "amount", new java.math.BigDecimal("250.50"))
                ));

        PrintScriptService realService = new PrintScriptService(
                templateRepository, dataProvider, realEnricher, realLayout,
                layoutLodopRenderer, realRuntime, recordAuthorization,
                realSpecResolver, realChargePreparer);

        Map<String, Object> result = realService.generateFromRecord(
                "10", "sales-order", 42L, PrintRenderOptions.defaults());

        @SuppressWarnings("unchecked")
        Map<String, String> resultData = (Map<String, String>) result.get("data");
        @SuppressWarnings("unchecked")
        List<Map<String, String>> resultItems = (List<Map<String, String>>) result.get("items");

        assertThat(resultData.get("totalChargeAmount")).isEqualTo("1250.50");
        assertThat(resultData.get("chargeItemsText")).contains("运费 1000元").contains("吊装费 250.50元");
        assertThat(resultItems).anySatisfy(row -> assertThat(row)
                .containsEntry("isChargeRow", "true")
                .containsEntry("chargeName", "运费")
                .containsEntry("chargeAmount", "1000.00"));
        assertThat(resultItems).anySatisfy(row -> assertThat(row).containsEntry("spec", "16*12"));
        assertThat(resultItems).anySatisfy(row -> assertThat(row).containsEntry("spec", "18*12"));

        // 3 次 bd_document_charge_item 查询去重为 1 次
        org.mockito.Mockito.verify(jdbc, org.mockito.Mockito.times(1)).queryForList(
                org.mockito.ArgumentMatchers.contains("bd_document_charge_item"),
                org.mockito.ArgumentMatchers.any(Object[].class));
        org.mockito.Mockito.verify(jdbc, org.mockito.Mockito.never()).queryForList(
                org.mockito.ArgumentMatchers.contains("bd_document_charge_item"),
                org.mockito.ArgumentMatchers.eq(String.class),
                org.mockito.ArgumentMatchers.any(Object[].class));
        // specLengthResolver 映射查询提升到明细循环外，只查 1 次
        assertThat(suffixCatalogCalls.get()).isEqualTo(1);
    }

    @Test
    void generateFromRecord_shouldFailFastWith406BeforeLoadingRecordWhenTemplateKindMismatches() {
        com.leo.erp.system.printtemplate.domain.entity.PrintTemplate pdfTemplate =
                new com.leo.erp.system.printtemplate.domain.entity.PrintTemplate();
        pdfTemplate.setId(11L);
        pdfTemplate.setStatus("ACTIVE");
        pdfTemplate.setBillType("sales-order");
        pdfTemplate.setTemplateType("PDF_FORM");
        org.mockito.Mockito.when(templateRepository.findByIdAndDeletedFlagFalse(11L))
                .thenReturn(java.util.Optional.of(pdfTemplate));

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        service.generateFromRecord("11", "sales-order", 42L,
                                PrintRenderOptions.defaults(), PrintOutput.Kind.LODOP_SCRIPT))
                .isInstanceOf(com.leo.erp.common.error.BusinessException.class)
                .extracting(ex -> ((com.leo.erp.common.error.BusinessException) ex).getErrorCode())
                .isEqualTo(com.leo.erp.common.error.ErrorCode.NOT_ACCEPTABLE);

        org.mockito.Mockito.verify(dataProvider, org.mockito.Mockito.never()).loadRecord("sales-order", 42L);
    }
}
