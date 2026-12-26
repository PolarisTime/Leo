package com.leo.erp.market.supplierprice.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.json.JsonMapper;
import com.leo.erp.common.api.ApiProblemFactory;
import com.leo.erp.common.config.JacksonConfig;
import com.leo.erp.common.exception.GlobalExceptionHandler;
import com.leo.erp.market.supplierprice.service.SupplierPriceService;
import com.leo.erp.market.supplierprice.web.dto.QuotedSupplierResponse;
import com.leo.erp.security.permission.PermissionCodes;
import com.leo.erp.security.permission.RequirePermission;
import io.swagger.v3.oas.annotations.Operation;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * {@code GET /v2.0/supplier-price-lists/quoted-suppliers} 的 HTTP 与序列化契约。
 *
 * <p>锁三件事：① 19 位雪花 ID 必须按 JSON 字符串输出（避免前端 JS Number 丢精度）；
 * ② {@code quotedItemCount} 按 JSON 数值输出（不误走全局 Long 转字符串规则）；
 * ③ 路由、读权限注解与 OpenAPI {@code @Operation} 摘要不回归。</p>
 */
@ExtendWith(MockitoExtension.class)
class SupplierPriceListControllerTest {

    private static final String PATH = "/v2.0/supplier-price-lists/quoted-suppliers";
    private static final long SNOWFLAKE_SUPPLIER_ID = 1900000000000000123L;

    @Mock
    private SupplierPriceService service;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        JsonMapper objectMapper = new JacksonConfig("Asia/Shanghai").createJsonMapper();
        ApiProblemFactory problemFactory = new ApiProblemFactory("Asia/Shanghai");
        SupplierPriceListController controller = new SupplierPriceListController(service);
        mockMvc = MockMvcBuilders
                .standaloneSetup(controller)
                .setMessageConverters(new JacksonJsonHttpMessageConverter(objectMapper.rebuild()))
                .setControllerAdvice(new GlobalExceptionHandler(problemFactory))
                .build();
    }

    @Test
    void quotedSuppliers_serializesSnowflakeIdAsStringAndCountAsNumber() throws Exception {
        when(service.quotedSuppliers()).thenReturn(List.of(
                new QuotedSupplierResponse(SNOWFLAKE_SUPPLIER_ID, 24L)));

        mockMvc.perform(get(PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].supplierId").isString())
                .andExpect(jsonPath("$[0].supplierId").value(String.valueOf(SNOWFLAKE_SUPPLIER_ID)))
                .andExpect(jsonPath("$[0].quotedItemCount").isNumber())
                .andExpect(jsonPath("$[0].quotedItemCount").value(24));

        verify(service).quotedSuppliers();
    }

    @Test
    void quotedSuppliers_returnsEmptyJsonArrayWhenNone() throws Exception {
        when(service.quotedSuppliers()).thenReturn(List.of());

        mockMvc.perform(get(PATH))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void lowestQuotes_serializesSnowflakeIdsAsStringsAndIncludesTiedSuppliersAndStatus() throws Exception {
        long listId1 = 1900000000000000201L;
        long listId2 = 1900000000000000202L;
        long supplierId2 = 1900000000000000124L;
        java.time.LocalDateTime t1 = java.time.LocalDateTime.of(2026, 12, 25, 15, 30, 0);
        java.time.LocalDateTime t2 = java.time.LocalDateTime.of(2026, 12, 25, 14, 0, 0);
        when(service.lowestQuotes("中天")).thenReturn(List.of(
                new SupplierPriceService.BrandQuote(
                        "中天", "盘螺", "HRB400E", 8, "-",
                        new java.math.BigDecimal("3380.00"), listId1, SNOWFLAKE_SUPPLIER_ID,
                        "物产中大", "物产", t1, "BUNDLED", "需搭配",
                        List.of(
                                new SupplierPriceService.TiedSupplier(
                                        SNOWFLAKE_SUPPLIER_ID, "物产中大", "物产", listId1,
                                        t1, "BUNDLED", "需搭配"),
                                new SupplierPriceService.TiedSupplier(
                                        supplierId2, "浙江钧叶", null, listId2,
                                        t2, "NORMAL", null)))));

        mockMvc.perform(get("/v2.0/supplier-price-lists/lowest-quotes").param("brandName", "中天"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].priceListId").isString())
                .andExpect(jsonPath("$[0].priceListId").value(String.valueOf(listId1)))
                .andExpect(jsonPath("$[0].supplierId").isString())
                .andExpect(jsonPath("$[0].supplierId").value(String.valueOf(SNOWFLAKE_SUPPLIER_ID)))
                .andExpect(jsonPath("$[0].priceStatus").value("BUNDLED"))
                .andExpect(jsonPath("$[0].remark").value("需搭配"))
                .andExpect(jsonPath("$[0].tiedSuppliers.length()").value(2))
                .andExpect(jsonPath("$[0].tiedSuppliers[0].supplierId").isString())
                .andExpect(jsonPath("$[0].tiedSuppliers[0].supplierId").value(String.valueOf(SNOWFLAKE_SUPPLIER_ID)))
                .andExpect(jsonPath("$[0].tiedSuppliers[0].shortName").value("物产"))
                .andExpect(jsonPath("$[0].tiedSuppliers[0].priceListId").isString())
                .andExpect(jsonPath("$[0].tiedSuppliers[0].priceStatus").value("BUNDLED"))
                .andExpect(jsonPath("$[0].tiedSuppliers[1].supplierId").isString())
                .andExpect(jsonPath("$[0].tiedSuppliers[1].supplierId").value(String.valueOf(supplierId2)))
                .andExpect(jsonPath("$[0].tiedSuppliers[1].shortName").doesNotExist())
                .andExpect(jsonPath("$[0].tiedSuppliers[1].priceStatus").value("NORMAL"));
    }

    @Test
    void contract_keepsReadPermissionAndOpenApiOperation() throws Exception {
        Method method = SupplierPriceListController.class.getDeclaredMethod("quotedSuppliers");
        assertThat(method.getAnnotation(GetMapping.class).value())
                .containsExactly("/quoted-suppliers");
        assertThat(method.getAnnotation(RequirePermission.class).value())
                .containsExactly(PermissionCodes.SUPPLIER_PRICE_LISTS_READ);
        Operation operation = method.getAnnotation(Operation.class);
        assertThat(operation).isNotNull();
        assertThat(operation.summary()).isNotBlank();
    }
}
