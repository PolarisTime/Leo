package com.leo.erp.common.config;

import com.leo.erp.common.api.PageResponse;
import com.leo.erp.market.quotation.web.dto.QuoteSheetResponse;
import com.leo.erp.sales.contract.web.dto.SalesContractResponse;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.converter.ResolvedSchema;
import io.swagger.v3.core.util.Json31;
import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.media.Schema;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 校验 Long/long 在 OpenAPI schema 中被标注为 string/int64，且不影响其它类型。
 */
class LongToStringModelConverterTest {

    private ModelConverters converters() {
        ModelConverters modelConverters = new ModelConverters();
        modelConverters.addConverter(new LongToStringModelConverter());
        return modelConverters;
    }

    private Schema<?> resolveSchema(Class<?> type) {
        return converters().readAllAsResolvedSchema(new AnnotatedType(type)).schema;
    }

    private Schema<?> resolveReferenced(Class<?> type, String name) {
        ResolvedSchema resolved = converters().readAllAsResolvedSchema(new AnnotatedType(type));
        return resolved.referencedSchemas.get(name);
    }

    private void assertStringInt64(Schema<?> schema) {
        assertThat(schema).isNotNull();
        assertThat(schema.getType()).isEqualTo("string");
        assertThat(schema.getFormat()).isEqualTo("int64");
    }

    @Test
    void quoteSheetResponseLongFieldsBecomeStrings() {
        Schema<?> schema = resolveSchema(QuoteSheetResponse.class);
        assertStringInt64(schema.getProperties().get("id"));
        assertStringInt64(schema.getProperties().get("projectId"));
        assertStringInt64(schema.getProperties().get("version"));

        Schema<?> brand = resolveReferenced(QuoteSheetResponse.class, "BrandResponse");
        assertStringInt64(brand.getProperties().get("id"));

        Schema<?> item = resolveReferenced(QuoteSheetResponse.class, "ItemResponse");
        assertStringInt64(item.getProperties().get("id"));

        Schema<?> price = resolveReferenced(QuoteSheetResponse.class, "ItemPriceResponse");
        assertStringInt64(price.getProperties().get("id"));
        assertStringInt64(price.getProperties().get("supplierId"));
    }

    @Test
    void salesContractResponseLongFieldsBecomeStrings() {
        Schema<?> schema = resolveSchema(SalesContractResponse.class);
        assertStringInt64(schema.getProperties().get("id"));
        assertStringInt64(schema.getProperties().get("customerId"));
        assertStringInt64(schema.getProperties().get("projectId"));
        assertStringInt64(schema.getProperties().get("version"));
    }

    @Test
    void pageResponseTotalElementsBecomesString() {
        Schema<?> schema = resolveSchema(PageResponse.class);
        assertStringInt64(schema.getProperties().get("totalElements"));
        assertThat(schema.getProperties().get("totalPages").getType()).isEqualTo("integer");
        assertThat(schema.getProperties().get("currentPage").getType()).isEqualTo("integer");
    }

    @Test
    void genericContainerElementsBecomeStrings() {
        Schema<?> schema = resolveSchema(LongCoverageSample.class);

        assertStringInt64(schema.getProperties().get("id"));
        assertStringInt64(schema.getProperties().get("primitiveId"));
        assertStringInt64(schema.getProperties().get("optionalId"));

        Schema<?> idList = schema.getProperties().get("idList");
        assertThat(idList.getType()).isEqualTo("array");
        assertStringInt64(idList.getItems());

        Schema<?> idArray = schema.getProperties().get("idArray");
        assertThat(idArray.getType()).isEqualTo("array");
        assertStringInt64(idArray.getItems());

        Schema<?> idMap = schema.getProperties().get("idMap");
        assertThat(idMap.getType()).isEqualTo("object");
        assertStringInt64((Schema<?>) idMap.getAdditionalProperties());
    }

    @Test
    void otherNumericAndTemporalTypesAreUnchanged() {
        Schema<?> schema = resolveSchema(LongCoverageSample.class);

        Schema<?> count = schema.getProperties().get("count");
        assertThat(count.getType()).isEqualTo("integer");
        assertThat(count.getFormat()).isEqualTo("int32");

        Schema<?> shortCount = schema.getProperties().get("shortCount");
        assertThat(shortCount.getType()).isEqualTo("integer");
        assertThat(shortCount.getFormat()).isNotEqualTo("int64");

        Schema<?> amount = schema.getProperties().get("amount");
        assertThat(amount.getType()).isEqualTo("number");

        Schema<?> date = schema.getProperties().get("date");
        assertThat(date.getType()).isEqualTo("string");
        assertThat(date.getFormat()).isEqualTo("date");

        Schema<?> dateTime = schema.getProperties().get("dateTime");
        assertThat(dateTime.getType()).isEqualTo("string");
        assertThat(dateTime.getFormat()).isEqualTo("date-time");

        Schema<?> flag = schema.getProperties().get("flag");
        assertThat(flag.getType()).isEqualTo("boolean");
    }

    @Test
    void converterIsIdempotent() {
        ModelConverters modelConverters = converters();
        ResolvedSchema first = modelConverters.readAllAsResolvedSchema(new AnnotatedType(SalesContractResponse.class));
        modelConverters.addConverter(new LongToStringModelConverter());
        ResolvedSchema second = modelConverters.readAllAsResolvedSchema(new AnnotatedType(SalesContractResponse.class));

        assertStringInt64((Schema<?>) first.schema.getProperties().get("id"));
        assertStringInt64((Schema<?>) second.schema.getProperties().get("id"));
    }

    /**
     * 雪花 ID 字段除 string/int64 外还必须带正整数约束与 19 位示例；
     * 非 ID 的 Long（分页 totalElements、行数等）保持 string/int64，不附加 ID 约束。
     */
    @Test
    void snowflakeIdFieldsCarryPositivePatternAnd19DigitExample() {
        Schema<?> schema = resolveSchema(SnowflakeAnnotatedSample.class);

        Schema<?> id = schema.getProperties().get("id");
        assertStringInt64(id);
        assertThat(id.getPattern()).isEqualTo("^[1-9]\\d{0,18}$");
        assertThat(id.getExample()).isEqualTo("1234567890123456789");

        Schema<?> customerId = schema.getProperties().get("customerId");
        assertStringInt64(customerId);
        assertThat(customerId.getPattern()).isEqualTo("^[1-9]\\d{0,18}$");

        Schema<?> totalElements = schema.getProperties().get("totalElements");
        assertStringInt64(totalElements);
        assertThat(totalElements.getPattern()).isNull();
        assertThat(totalElements.getExample()).isNull();
    }

    /** 真实 DTO 验证：@SnowflakeId 标注的请求字段在 OpenAPI 中带约束。 */
    @Test
    void realRequestDtoSnowflakeIdFieldsCarryConstraints() {
        Schema<?> schema = resolveSchema(com.leo.erp.sales.order.web.dto.SalesOrderRequest.class);

        Schema<?> customerId = schema.getProperties().get("customerId");
        assertThat(customerId.getType()).isEqualTo("string");
        assertThat(customerId.getPattern()).isEqualTo("^[1-9]\\d{0,18}$");
        assertThat(customerId.getExample()).isEqualTo("1234567890123456789");
    }

    /**
     * SpringDoc 3.x 默认输出 OpenAPI 3.1（{@code ModelConverters(true)} + {@code Json31}）：
     * 3.1 序列化只读取 {@code schema.getTypes()} 而忽略 {@code schema.getType()}，且 {@code JsonSchema.setExample}
     * 会依据 {@code types} 把纯数字字符串转成 {@code Long}。此处直接校验 3.1 线协议 JSON 契约。
     */
    @Test
    void openApi31SerializesLongAsStringAndKeepsStringExample() {
        ModelConverters oas31Converters = new ModelConverters(true);
        oas31Converters.addConverter(new LongToStringModelConverter());

        Schema<?> contractSchema = oas31Converters
                .readAllAsResolvedSchema(new AnnotatedType(SalesContractResponse.class)).schema;
        JsonNode contractJson = Json31.mapper().valueToTree(contractSchema);
        JsonNode idNode = contractJson.path("properties").path("id");
        assertThat(idNode.path("type").asString()).isEqualTo("string");
        assertThat(idNode.path("format").asString()).isEqualTo("int64");

        Schema<?> requestSchema = oas31Converters
                .readAllAsResolvedSchema(new AnnotatedType(com.leo.erp.sales.order.web.dto.SalesOrderRequest.class))
                .schema;
        JsonNode requestJson = Json31.mapper().valueToTree(requestSchema);
        JsonNode customerIdNode = requestJson.path("properties").path("customerId");
        assertThat(customerIdNode.path("type").asString()).isEqualTo("string");
        assertThat(customerIdNode.path("format").asString()).isEqualTo("int64");
        assertThat(customerIdNode.path("pattern").asString()).isEqualTo("^[1-9]\\d{0,18}$");
        assertThat(customerIdNode.path("example").isString()).isTrue();
        assertThat(customerIdNode.path("example").asString()).isEqualTo("1234567890123456789");

        Schema<?> coverageSchema = oas31Converters
                .readAllAsResolvedSchema(new AnnotatedType(LongCoverageSample.class)).schema;
        JsonNode coverageJson = Json31.mapper().valueToTree(coverageSchema);
        assertThat(coverageJson.path("properties").path("idList").path("items").path("type").asString())
                .isEqualTo("string");
        assertThat(coverageJson.path("properties").path("count").path("type").asString())
                .isEqualTo("integer");
        assertThat(coverageJson.path("properties").path("amount").path("type").asString())
                .isEqualTo("number");
        assertThat(coverageJson.path("properties").path("flag").path("type").asString())
                .isEqualTo("boolean");
    }

    @Test
    void openApi31NullableLongPreservesNullTypeAndStringifiesNumericExample() {
        LongToStringModelConverter converter = new LongToStringModelConverter();
        JsonSchema integerNullable = new JsonSchema();
        integerNullable.setTypes(new LinkedHashSet<>(List.of("integer", "null")));
        integerNullable.setFormat("int64");
        integerNullable.setExample(1234567890123456789L);

        Schema<?> resolved = converter.resolve(
                new AnnotatedType(Long.class),
                null,
                List.<io.swagger.v3.core.converter.ModelConverter>of((t, ctx, chain) -> integerNullable).iterator()
        );

        assertThat(resolved.getType()).isEqualTo("string");
        assertThat(resolved.getTypes()).containsExactly("string", "null");
        assertThat(resolved.getExample()).isEqualTo("1234567890123456789");

        JsonNode json = Json31.mapper().valueToTree(resolved);
        assertThat(json.path("type").isArray()).isTrue();
        assertThat(json.path("type").get(0).asString()).isEqualTo("string");
        assertThat(json.path("type").get(1).asString()).isEqualTo("null");
        assertThat(json.path("example").isString()).isTrue();
    }

    record SnowflakeAnnotatedSample(
            @com.leo.erp.common.validation.SnowflakeId Long id,
            @com.leo.erp.common.validation.SnowflakeId Long customerId,
            Long totalElements
    ) {
    }

    record LongCoverageSample(
            Long id,
            long primitiveId,
            Integer count,
            Short shortCount,
            Byte byteCount,
            BigDecimal amount,
            LocalDate date,
            LocalDateTime dateTime,
            boolean flag,
            List<Long> idList,
            Long[] idArray,
            Map<String, Long> idMap,
            Optional<Long> optionalId
    ) {
    }
}
