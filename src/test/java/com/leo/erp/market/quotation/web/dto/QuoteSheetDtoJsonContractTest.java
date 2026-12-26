package com.leo.erp.market.quotation.web.dto;

import tools.jackson.databind.ObjectMapper;
import com.leo.erp.common.config.JacksonConfig;
import com.leo.erp.market.quotation.domain.enums.QuoteRowType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 报价单 DTO JSON 契约: 雪花 ID 必须输出为字符串。 */
class QuoteSheetDtoJsonContractTest {

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new JacksonConfig("Asia/Shanghai").createJsonMapper();
    }

    @Test
    void response_serializesSnowflakeIdAsString() throws Exception {
        QuoteSheetResponse response = new QuoteSheetResponse(
                9223372036854775807L, "9223372036854775807", "9月9日报单", 123L, "云潮筝鸣府",
                LocalDate.of(2026, 9, 9), LocalDate.of(2026, 9, 10), "9:30 上午", new BigDecimal("30.00"),
                false, true, "QUOTING", null,
                List.of(new QuoteSheetResponse.BrandResponse(1L, "中天", new BigDecimal("30.00"), 0)),
                List.of(new QuoteSheetResponse.ItemResponse(2L, 1, QuoteRowType.PRODUCT, "螺纹钢",
                        "HRB400E", 12, "9米", "急单",
                        new BigDecimal("10.00000000"),
                        List.of(new QuoteSheetResponse.ItemPriceResponse(
                                3L, "中天", new BigDecimal("3280.00"), 77L, "杭州物资")))),
                null, null, 7L);

        String json = objectMapper.writeValueAsString(response);

        assertThat(json).contains("\"id\":\"9223372036854775807\"");
        assertThat(json).contains("\"projectId\":\"123\"");
        assertThat(json).contains("\"orderDate\":\"2026-09-09\"");
        assertThat(json).contains("\"spec\":12");
        assertThat(json).contains("\"specQuantityLocked\":true");
        assertThat(json).contains("\"version\":\"7\"");
        assertThat(json).contains("\"rowType\":\"PRODUCT\"");
        assertThat(json).contains("\"remark\":\"急单\"");
        assertThat(json).contains("\"lockedFreight\":null");
    }

    @Test
    void response_serializesLockedFreightWhenPresent() throws Exception {
        QuoteSheetResponse response = new QuoteSheetResponse(
                1L, "1", "锁定报单", 123L, "云潮筝鸣府",
                LocalDate.of(2026, 9, 9), LocalDate.of(2026, 9, 10), "9:30 上午", new BigDecimal("30.00"),
                false, true, new BigDecimal("35.50"), "QUOTING", null, List.of(), List.of(),
                null, null, 2L);

        String json = objectMapper.writeValueAsString(response);

        assertThat(json).contains("\"specQuantityLocked\":true");
        assertThat(json).contains("\"lockedFreight\":35.50");
    }

    @Test
    void request_deserializesItemRemark() throws Exception {
        String json = "{\"name\":\"9月9日报单\",\"orderDate\":\"2026-09-09\",\"refDate\":\"2026-09-10\","
                + "\"refPeriod\":\"9:30 上午\","
                + "\"brands\":[{\"brandName\":\"中天\",\"freight\":30}],"
                + "\"items\":[{\"rowType\":\"PRODUCT\",\"category\":\"螺纹钢\",\"material\":\"HRB400E\","
                + "\"spec\":12,\"length\":\"9米\",\"ton\":10,\"remark\":\"发货前确认\","
                + "\"prices\":[{\"brandName\":\"中天\",\"spotPrice\":3280}]}]}";

        QuoteSheetRequest request = objectMapper.readValue(json, QuoteSheetRequest.class);

        assertThat(request.items().get(0).remark()).isEqualTo("发货前确认");
    }

    @Test
    void request_deserializesRowTypeAndAllowsSeparatorWithoutProductFields() throws Exception {
        String json = "{\"name\":\"9月9日报单\",\"orderDate\":\"2026-09-09\",\"refDate\":\"2026-09-10\","
                + "\"refPeriod\":\"9:30 上午\","
                + "\"brands\":[{\"brandName\":\"中天\",\"freight\":30}],"
                + "\"items\":[{\"rowType\":\"PRODUCT\",\"category\":\"螺纹钢\",\"material\":\"HRB400E\","
                + "\"spec\":12,\"length\":\"9米\",\"ton\":10,\"prices\":[{\"brandName\":\"中天\",\"spotPrice\":3280}]},"
                + "{\"rowType\":\"SEPARATOR\"}]}";

        QuoteSheetRequest request = objectMapper.readValue(json, QuoteSheetRequest.class);

        assertThat(request.items()).hasSize(2);
        assertThat(request.items().get(0).rowType()).isEqualTo(QuoteRowType.PRODUCT);
        assertThat(request.items().get(1).rowType()).isEqualTo(QuoteRowType.SEPARATOR);
        assertThat(request.items().get(1).category()).isNull();
    }

    @Test
    void request_deserializesSpecQuantityLocked() throws Exception {
        String json = "{\"name\":\"9月9日报单\",\"orderDate\":\"2026-09-09\",\"refDate\":\"2026-09-10\","
                + "\"refPeriod\":\"9:30 上午\",\"specQuantityLocked\":true,"
                + "\"brands\":[{\"brandName\":\"中天\",\"freight\":30}],"
                + "\"items\":[{\"category\":\"螺纹钢\",\"material\":\"HRB400E\",\"spec\":12,\"length\":\"9米\","
                + "\"ton\":10,\"prices\":[{\"brandName\":\"中天\",\"spotPrice\":3280}]}]}";

        QuoteSheetRequest request = objectMapper.readValue(json, QuoteSheetRequest.class);

        assertThat(request.specQuantityLocked()).isTrue();
    }

    @Test
    void request_deserializesSpecAndLength() throws Exception {
        String json = "{\"name\":\"9月9日报单\",\"orderDate\":\"2026-09-09\",\"refDate\":\"2026-09-10\","
                + "\"refPeriod\":\"9:30 上午\",\"brands\":[{\"brandName\":\"中天\",\"freight\":30}],"
                + "\"items\":[{\"category\":\"螺纹钢\",\"material\":\"HRB400E\",\"spec\":12,\"length\":\"9米\","
                + "\"ton\":10,\"prices\":[{\"brandName\":\"中天\",\"spotPrice\":3280}]}]}";

        QuoteSheetRequest request = objectMapper.readValue(json, QuoteSheetRequest.class);

        assertThat(request.items().get(0).spec()).isEqualTo(12);
        assertThat(request.items().get(0).prices().get(0).spotPrice()).isEqualByComparingTo("3280");
    }

    /**
     * 解耦契约: 报单行的请求/响应 DTO 不得存在任何采购订单字段。
     * <p>三层锁定: 记录组件(编译期契约) / 响应 JSON 键 / 历史请求体按未知字段忽略。</p>
     */
    @Test
    void itemDtos_haveNoPurchaseOrderFields() throws Exception {
        List<String> purchaseFields = List.of(
                "purchaseOrderId", "purchaseOrderNo", "purchaseOrderItemId", "purchaseOrderLinks", "purchased");

        assertThat(QuoteSheetRequest.ItemRequest.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .doesNotContainAnyElementsOf(purchaseFields);
        assertThat(QuoteSheetResponse.ItemResponse.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .doesNotContainAnyElementsOf(purchaseFields);

        QuoteSheetResponse response = new QuoteSheetResponse(
                1L, "1", "报单", null, null,
                LocalDate.of(2026, 9, 9), LocalDate.of(2026, 9, 10), "9:30 上午", new BigDecimal("30.00"),
                false, false, "QUOTING", null, List.of(),
                List.of(new QuoteSheetResponse.ItemResponse(2L, 1, QuoteRowType.PRODUCT, "螺纹钢",
                        "HRB400E", 12, "9米", null, new BigDecimal("10.00000000"), true,
                        List.of())),
                null, null, 1L);

        String json = objectMapper.writeValueAsString(response);
        assertThat(json).doesNotContain("purchaseOrder");
        assertThat(json).doesNotContain("\"purchased\"");
        assertThat(json).contains("\"locked\":true");

        // 历史请求体携带采购订单字段: 行 DTO 已无对应组件, 按未知字段忽略, 其余字段照常反序列化。
        String legacyRequest = "{\"name\":\"9月9日报单\",\"orderDate\":\"2026-09-09\",\"refDate\":\"2026-09-10\","
                + "\"refPeriod\":\"9:30 上午\",\"brands\":[{\"brandName\":\"中天\",\"freight\":30}],"
                + "\"items\":[{\"category\":\"螺纹钢\",\"material\":\"HRB400E\",\"spec\":12,\"length\":\"9米\","
                + "\"ton\":10,\"purchased\":true,\"purchaseOrderId\":\"88\",\"purchaseOrderNo\":\"PO-88\","
                + "\"purchaseOrderLinks\":[],\"prices\":[{\"brandName\":\"中天\",\"spotPrice\":3280}]}]}";
        QuoteSheetRequest request = objectMapper.readValue(legacyRequest, QuoteSheetRequest.class);
        assertThat(request.items().get(0).ton()).isEqualByComparingTo("10");
        assertThat(request.items().get(0).locked()).isNull();
    }

    /** 请求体可携带「代取来源材质」（前端 substituteMaterialOf 算出后下发）。 */
    @Test
    void request_deserializesPriceSourceMaterial() throws Exception {
        String json = "{\"name\":\"9月9日报单\",\"orderDate\":\"2026-09-09\",\"refDate\":\"2026-09-10\","
                + "\"refPeriod\":\"9:30 上午\",\"brands\":[{\"brandName\":\"中天\",\"freight\":30}],"
                + "\"items\":[{\"category\":\"螺纹钢\",\"material\":\"HRB400\",\"spec\":12,\"length\":\"9米\","
                + "\"ton\":10,\"prices\":[{\"brandName\":\"中天\",\"spotPrice\":3280,"
                + "\"sourceMaterial\":\"HRB400E\"}]}]}";

        QuoteSheetRequest request = objectMapper.readValue(json, QuoteSheetRequest.class);

        assertThat(request.items().get(0).prices().get(0).sourceMaterial()).isEqualTo("HRB400E");
    }

    /** 响应体字段名锁死为 spotSourceMaterial —— 前端角标直接依赖该名字。 */
    @Test
    void response_serializesSpotSourceMaterial() throws Exception {
        QuoteSheetResponse response = new QuoteSheetResponse(
                1L, "1", "报单", null, null,
                LocalDate.of(2026, 9, 9), LocalDate.of(2026, 9, 10), "9:30 上午", new BigDecimal("30.00"),
                false, false, "QUOTING", null, List.of(),
                List.of(new QuoteSheetResponse.ItemResponse(2L, 1, QuoteRowType.PRODUCT, "螺纹钢",
                        "HRB400", 12, "9米", null, new BigDecimal("10.00000000"),
                        List.of(new QuoteSheetResponse.ItemPriceResponse(
                                3L, "中天", new BigDecimal("3280.00"), null, null, "HRB400E")))),
                null, null, 1L);

        String json = objectMapper.writeValueAsString(response);

        assertThat(json).contains("\"spotSourceMaterial\":\"HRB400E\"");
    }

    /** 未代取时必须明确输出 null（不是缺字段），前端据此判定"无角标"。 */
    @Test
    void response_serializesNullSpotSourceMaterialForExactEntry() throws Exception {
        QuoteSheetResponse response = new QuoteSheetResponse(
                1L, "1", "报单", null, null,
                LocalDate.of(2026, 9, 9), LocalDate.of(2026, 9, 10), "9:30 上午", new BigDecimal("30.00"),
                false, false, "QUOTING", null, List.of(),
                List.of(new QuoteSheetResponse.ItemResponse(2L, 1, QuoteRowType.PRODUCT, "螺纹钢",
                        "HRB400E", 12, "9米", null, new BigDecimal("10.00000000"),
                        List.of(new QuoteSheetResponse.ItemPriceResponse(
                                3L, "中天", new BigDecimal("3280.00"), null, null, null)))),
                null, null, 1L);

        String json = objectMapper.writeValueAsString(response);

        assertThat(json).contains("\"spotSourceMaterial\":null");
    }

    /** 行顺序请求: 雪花 ID 只接受十进制字符串。 */
    @Test
    void itemOrderRequest_acceptsDecimalStringIds() throws Exception {        QuoteSheetItemOrderRequest request = objectMapper.readValue(
                "{\"itemIds\":[\"9223372036854775807\",\"301\"]}", QuoteSheetItemOrderRequest.class);

        assertThat(request.itemIds()).containsExactly(9223372036854775807L, 301L);
    }

    /** 行顺序请求: 数值型雪花 ID 必须被拒绝(JS Number 会丢低位)。 */
    @Test
    void itemOrderRequest_rejectsNumericIds() {
        assertThatThrownBy(() -> objectMapper.readValue(
                "{\"itemIds\":[9223372036854775807]}", QuoteSheetItemOrderRequest.class))
                .hasMessageContaining("雪花 ID 必须以十进制字符串传递");
    }

    /** 行顺序请求: 非正整数/非数字字符串一律拒绝。 */
    @Test
    void itemOrderRequest_rejectsInvalidIds() {
        assertThatThrownBy(() -> objectMapper.readValue(
                "{\"itemIds\":[\"0\"]}", QuoteSheetItemOrderRequest.class))
                .hasMessageContaining("雪花 ID 必须为正整数");
        assertThatThrownBy(() -> objectMapper.readValue(
                "{\"itemIds\":[\"abc\"]}", QuoteSheetItemOrderRequest.class))
                .hasMessageContaining("雪花 ID 必须为十进制整数字符串");
    }
}
