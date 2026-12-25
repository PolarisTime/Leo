package com.leo.erp.system.printtemplate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.leo.erp.common.error.BusinessException;
import com.leo.erp.common.error.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Slf4j
@Component
class PrintRecordEnricher {

    private static final String TYPE_DATA_LOOKUP = "dataLookup";
    private static final String TYPE_ITEM_LOOKUP_BY_FIELD = "itemLookupByField";
    private static final String TYPE_CHARGE_ITEM_SUMMARY = "chargeItemSummary";
    private static final String RESULT_LIST = "list";
    private static final String SETTLEMENT_COMPANY_ID = "settlementCompanyId";
    private static final String SETTLEMENT_COMPANY_NAME = "settlementCompanyName";
    private static final Pattern READ_ONLY_SQL = Pattern.compile("(?is)^\\s*(?:select|with)\\b.*");

    private final JdbcTemplate jdbc;
    private final PrintRecordFieldFormatter formatter;
    private final PrintRuntimeProperties runtimeProperties;

    PrintRecordEnricher(JdbcTemplate jdbc, PrintRecordFieldFormatter formatter, PrintRuntimeProperties runtimeProperties) {
        this.jdbc = jdbc;
        this.formatter = formatter;
        this.runtimeProperties = runtimeProperties;
    }

    private static final String CHARGE_ITEM_TABLE = "bd_document_charge_item";
    private static final String TOTAL_CHARGE_AMOUNT_FIELD = "totalChargeAmount";

    boolean needsChargeItems(String moduleKey) {
        for (JsonNode rule : runtimeProperties.childObjects(runtimeProperties.enrichers(moduleKey))) {
            String sql = runtimeProperties.text(rule, "sql", "");
            if (sql.contains(CHARGE_ITEM_TABLE)) {
                return true;
            }
        }
        return false;
    }

    void enrich(String moduleKey, Map<String, String> data, List<Map<String, String>> items) {
        enrich(moduleKey, data, items, null);
    }

    void enrich(String moduleKey,
                Map<String, String> data,
                List<Map<String, String>> items,
                List<Map<String, Object>> preloadedChargeItems) {
        for (JsonNode rule : runtimeProperties.childObjects(runtimeProperties.enrichers(moduleKey))) {
            String type = runtimeProperties.text(rule, "type", "");
            try {
                if (TYPE_DATA_LOOKUP.equals(type)) {
                    applyDataLookup(data, rule, preloadedChargeItems);
                } else if (TYPE_ITEM_LOOKUP_BY_FIELD.equals(type)) {
                    applyItemLookup(data, items, rule);
                } else if (TYPE_CHARGE_ITEM_SUMMARY.equals(type)) {
                    applyChargeItemSummary(data, rule, preloadedChargeItems);
                }
            } catch (RuntimeException ex) {
                // SQL 执行异常升为 WARN：缺字段照常出单会打出不完整单据，必须可发现。
                log.warn("打印字段补充失败, moduleKey={}, type={}", moduleKey, type, ex);
            }
        }
        enrichSettlementCompanyName(data);
    }

    private void enrichSettlementCompanyName(Map<String, String> data) {
        Object argument = longArgument(formatter.value(data, SETTLEMENT_COMPANY_ID));
        if (argument == null) {
            return;
        }
        try {
            List<String> values = jdbc.queryForList(
                    "SELECT company_name FROM sys_company_setting WHERE id = ? AND deleted_flag = FALSE",
                    String.class,
                    argument
            );
            String companyName = values == null || values.isEmpty() ? null : values.get(0);
            if (companyName != null && !companyName.isBlank()) {
                data.put(SETTLEMENT_COMPANY_NAME, companyName);
            }
        } catch (RuntimeException ex) {
            log.warn("打印结算主体匹配失败, settlementCompanyId={}", argument, ex);
        }
    }

    private void applyDataLookup(Map<String, String> data,
                                 JsonNode rule,
                                 List<Map<String, Object>> preloadedChargeItems) {
        String targetField = runtimeProperties.text(rule, "targetField", "");
        if (targetField.isBlank()) {
            return;
        }
        if (runtimeProperties.bool(rule, "stopWhenPresent", false) && !formatter.value(data, targetField).isBlank()) {
            return;
        }
        Object[] arguments = arguments(data, rule);
        if (arguments.length == 0) {
            return;
        }

        String sql = runtimeProperties.text(rule, "sql", "");
        assertReadOnlySql(sql);
        if (preloadedChargeItems != null
                && TOTAL_CHARGE_AMOUNT_FIELD.equals(targetField)
                && sql.contains(CHARGE_ITEM_TABLE)) {
            BigDecimal total = BigDecimal.ZERO;
            for (Map<String, Object> row : preloadedChargeItems) {
                total = total.add(toAmount(row.get("amount")));
            }
            data.put(targetField, PrintItemFormatting.plainAmount(total));
            return;
        }
        if (RESULT_LIST.equals(runtimeProperties.text(rule, "result", ""))) {
            List<String> values = jdbc.queryForList(sql, String.class, arguments);
            if (!values.isEmpty()) {
                data.put(targetField, String.join(runtimeProperties.text(rule, "join", ""), values));
            }
            return;
        }

        List<String> values = jdbc.queryForList(sql, String.class, arguments);
        if (!values.isEmpty() && !values.get(0).isBlank()) {
            data.put(targetField, values.get(0));
        }
    }

    /**
     * 附加费用明细：逐行拼成「名称 金额元（大写…）」，空费用回退为配置文案。
     * 金额大写由 {@link ChineseAmountFormatter} 统一处理，SQL 只负责取名称与金额。
     */
    private void applyChargeItemSummary(Map<String, String> data,
                                        JsonNode rule,
                                        List<Map<String, Object>> preloadedChargeItems) {
        String targetField = runtimeProperties.text(rule, "targetField", "");
        if (targetField.isBlank()) {
            return;
        }
        Object[] arguments = arguments(data, rule);
        if (arguments.length == 0) {
            return;
        }
        String sql = runtimeProperties.text(rule, "sql", "");
        assertReadOnlySql(sql);
        List<Map<String, Object>> rows = (preloadedChargeItems != null && sql.contains(CHARGE_ITEM_TABLE))
                ? preloadedChargeItems
                : jdbc.queryForList(sql, arguments);
        if (rows.isEmpty()) {
            data.put(targetField, runtimeProperties.text(rule, "emptyText", ""));
            return;
        }
        String separator = runtimeProperties.text(rule, "separator", "、");
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String name = String.valueOf(row.getOrDefault("charge_name", "")).trim();
            BigDecimal amount = toAmount(row.get("amount"));
            parts.add(name + " " + ChineseAmountFormatter.plain(amount)
                    + "元（大写" + ChineseAmountFormatter.toWords(amount) + "）");
        }
        // prefix 承载「| 附加费用：」等展示前缀，空费用时整体隐藏由 emptyText="" 控制。
        data.put(targetField, runtimeProperties.text(rule, "prefix", "") + String.join(separator, parts));
    }

    private BigDecimal toAmount(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            // 整数类型必须走 longValue：doubleValue() 对大整数（雪花 ID / 长金额）会丢精度；
            // 浮点类型用十进制字面量构造，避免多一次二进制中间转换。
            if (number instanceof Integer || number instanceof Long
                    || number instanceof Short || number instanceof Byte) {
                return BigDecimal.valueOf(number.longValue());
            }
            return new BigDecimal(number.toString());
        }
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException ignored) {
            return BigDecimal.ZERO;
        }
    }

    private Object[] arguments(Map<String, String> data, JsonNode rule) {
        JsonNode sourceFields = rule.path("sourceFields");
        if (sourceFields.isArray()) {
            List<Object> values = new ArrayList<>();
            for (JsonNode sourceField : sourceFields) {
                String rawValue = formatter.value(data, sourceField.asText("")).trim();
                if (rawValue.isEmpty()) {
                    return new Object[0];
                }
                values.add(rawValue);
            }
            return values.toArray();
        }
        Object argument = argument(data, rule);
        return argument == null ? new Object[0] : new Object[]{argument};
    }

    private Object argument(Map<String, String> data, JsonNode rule) {
        String sourceField = runtimeProperties.text(rule, "sourceField", "");
        String rawValue = formatter.value(data, sourceField).trim();
        if (rawValue.isEmpty()) {
            return null;
        }
        if ("long".equals(runtimeProperties.text(rule, "argumentType", ""))) {
            try {
                return Long.valueOf(rawValue);
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return rawValue;
    }

    private Long longArgument(String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(rawValue.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void applyItemLookup(Map<String, String> data, List<Map<String, String>> items, JsonNode rule) {
        if (items == null || items.isEmpty()) {
            return;
        }
        String sourceField = runtimeProperties.text(rule, "sourceField", "");
        Set<String> sourceValues = sourceValues(items, sourceField);
        if (sourceValues.isEmpty()) {
            return;
        }

        String sql = placeholders(runtimeProperties.text(rule, "sql", ""), sourceValues.size());
        assertReadOnlySql(sql);
        List<Map<String, Object>> rows = jdbc.queryForList(sql, sourceValues.toArray());
        Map<String, Map<String, Object>> rowsByKey = rowsByKey(rows, runtimeProperties.text(rule, "lookupKeyColumn", ""));
        Map<String, JsonNode> targetFields = runtimeProperties.childFields(rule.path("targetFields"));
        Map<String, JsonNode> fallbackFields = runtimeProperties.childFields(rule.path("fallbackFields"));
        for (Map<String, String> item : items) {
            Map<String, Object> row = rowsByKey.get(formatter.value(item, sourceField));
            if (row == null) {
                applyFallbacks(data, item, fallbackFields);
                continue;
            }
            applyTargetFields(item, row, targetFields);
        }
    }

    private Set<String> sourceValues(List<Map<String, String>> items, String sourceField) {
        Set<String> values = new LinkedHashSet<>();
        for (Map<String, String> item : items) {
            String value = formatter.value(item, sourceField).trim();
            if (!value.isEmpty()) {
                values.add(value);
            }
        }
        return values;
    }

    private void assertReadOnlySql(String sql) {
        if (sql == null || !READ_ONLY_SQL.matcher(sql).matches() || sql.contains(";")) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "打印字段补充 SQL 必须是只读查询");
        }
    }

    private String placeholders(String sql, int size) {
        if (size <= 0) {
            return sql;
        }
        return sql.replace(":values", String.join(",", java.util.Collections.nCopies(size, "?")));
    }

    private Map<String, Map<String, Object>> rowsByKey(List<Map<String, Object>> rows, String lookupKeyColumn) {
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        if (lookupKeyColumn.isBlank()) {
            return result;
        }
        for (Map<String, Object> row : rows) {
            Object key = row.get(lookupKeyColumn);
            if (key != null) {
                result.put(formatter.stringValue(key), row);
            }
        }
        return result;
    }

    private void applyTargetFields(Map<String, String> item, Map<String, Object> row, Map<String, JsonNode> targetFields) {
        for (Map.Entry<String, JsonNode> entry : targetFields.entrySet()) {
            Object value = row.get(entry.getValue().asText(""));
            if (value != null) {
                item.put(entry.getKey(), formatter.stringValue(value));
            }
        }
    }

    private void applyFallbacks(Map<String, String> data, Map<String, String> item, Map<String, JsonNode> fallbackFields) {
        for (Map.Entry<String, JsonNode> entry : fallbackFields.entrySet()) {
            String value = formatter.value(data, entry.getValue().asText(""));
            if (!value.isBlank()) {
                item.put(entry.getKey(), value);
            }
        }
    }
}
