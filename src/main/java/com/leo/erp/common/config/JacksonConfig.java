package com.leo.erp.common.config;

import com.leo.erp.common.json.ScaledBigDecimalSerializer;
import com.leo.erp.common.json.SnowflakeIdStrictModule;
import com.leo.erp.common.json.TrimmingStringDeserializer;
import com.leo.erp.common.support.DateTimeFormatSupport;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

@Configuration
public class JacksonConfig {

    private final ZoneId zone;

    public JacksonConfig(@Value("${leo.timezone:Asia/Shanghai}") String timezone) {
        try {
            this.zone = ZoneId.of(timezone);
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid timezone configured: " + timezone, e);
        }
    }

    @Bean
    public JsonMapperBuilderCustomizer jsonMapperBuilderCustomizer() {
        return builder -> builder
                // Jackson 3 默认开启 FAIL_ON_NULL_FOR_PRIMITIVES，前端请求体省略可选 primitive boolean（如 audit/hideUnitPrice）
                // 时需沿用 Boot 3 / Jackson 2 语义默认反序列化为 false，保持 API 契约向后兼容。
                .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                // 请求体里带 @SnowflakeId 的 Long 只接受十进制字符串；非 ID 的 Long 仍走下方宽松反序列化
                .addModule(new SnowflakeIdStrictModule())
                .addModule(leoCoreModule());
    }

    /**
     * 供非 Spring 容器场景（单测/契约测试）构建与运行态同口径的 {@link JsonMapper}，
     * 避免多处手工拼装自定义器造成序列化规则漂移。
     */
    public JsonMapper createJsonMapper() {
        JsonMapper.Builder builder = JsonMapper.builder();
        jsonMapperBuilderCustomizer().customize(builder);
        return builder.build();
    }

    private SimpleModule leoCoreModule() {
        SimpleModule module = new SimpleModule("leo-core-jackson-module");
        module.addSerializer(Long.class, ToStringSerializer.instance);
        module.addSerializer(Long.TYPE, ToStringSerializer.instance);
        module.addDeserializer(Long.class, new SnowflakeSafeLongDeserializer());
        module.addDeserializer(Long.TYPE, new SnowflakeSafeLongDeserializer());
        module.addDeserializer(String.class, new TrimmingStringDeserializer());
        module.addSerializer(BigDecimal.class, new ScaledBigDecimalSerializer());
        module.addSerializer(LocalDateTime.class, new IsoLocalDateTimeSerializer());
        module.addDeserializer(LocalDateTime.class, new FlexibleLocalDateTimeDeserializer());
        module.addSerializer(LocalDate.class, new IsoLocalDateSerializer());
        module.addDeserializer(LocalDate.class, new FlexibleLocalDateDeserializer());
        return module;
    }

    /**
     * 雪花 ID 入参加固：允许十进制字符串；数值仅接受 ≤ 2^53-1 的安全整数，
     * 超出范围（前端用 Number 处理会丢低位）直接拒绝，返回 400。
     */
    static class SnowflakeSafeLongDeserializer extends ValueDeserializer<Long> {
        private static final long JS_MAX_SAFE_INTEGER = 9007199254740991L;

        @Override
        public Long deserialize(JsonParser p, DeserializationContext ctxt) {
            JsonToken token = p.currentToken();
            if (token == JsonToken.VALUE_NUMBER_INT) {
                long value = p.getLongValue();
                if (value > JS_MAX_SAFE_INTEGER || value < -JS_MAX_SAFE_INTEGER) {
                    throw InvalidFormatException.from(
                            p,
                            "ID 数值超出 JavaScript 安全整数范围，请以十进制字符串传递",
                            value,
                            Long.class
                    );
                }
                return value;
            }
            if (token == JsonToken.VALUE_STRING) {
                String text = p.getString().trim();
                if (text.isEmpty()) {
                    return null;
                }
                try {
                    return Long.parseLong(text);
                } catch (NumberFormatException e) {
                    throw InvalidFormatException.from(p, "ID 必须为十进制整数字符串", text, Long.class);
                }
            }
            return (Long) ctxt.handleUnexpectedToken(Long.class, p);
        }
    }

    /** API 日期统一输出 ISO-8601。 */
    class IsoLocalDateSerializer extends ValueSerializer<LocalDate> {
        @Override
        public void serialize(LocalDate value, JsonGenerator gen, SerializationContext provider) {
            gen.writeString(value.format(DateTimeFormatter.ISO_LOCAL_DATE));
        }
    }

    /** API 日期时间统一输出带时区偏移的 ISO-8601。 */
    class IsoLocalDateTimeSerializer extends ValueSerializer<LocalDateTime> {
        @Override
        public void serialize(LocalDateTime value, JsonGenerator gen, SerializationContext provider) {
            gen.writeString(value.atZone(zone).toOffsetDateTime()
                    .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        }
    }

    /** Deserialize LocalDateTime from epoch millis (number) or "yyyy-MM-dd HH:mm:ss" (string). */
    class FlexibleLocalDateTimeDeserializer extends ValueDeserializer<LocalDateTime> {
        private static final DateTimeFormatter FMT = DateTimeFormatSupport.DATE_TIME_FORMATTER;

        @Override
        public LocalDateTime deserialize(JsonParser p, DeserializationContext ctxt) {
            if (p.currentToken() == JsonToken.VALUE_NUMBER_INT) {
                long epoch = p.getLongValue();
                return Instant.ofEpochMilli(epoch).atZone(zone).toLocalDateTime();
            }
            String text = p.getString().trim();
            try {
                return OffsetDateTime.parse(text, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                        .atZoneSameInstant(zone)
                        .toLocalDateTime();
            } catch (DateTimeParseException ignored) {
                // Continue with local and legacy representations.
            }
            try {
                return LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            } catch (DateTimeParseException ignored) {
                // Continue with the legacy representation.
            }
            try {
                return LocalDateTime.parse(text, FMT);
            } catch (DateTimeParseException e) {
                long epoch = Long.parseLong(text);
                return Instant.ofEpochMilli(epoch).atZone(zone).toLocalDateTime();
            }
        }
    }

    /** Deserialize LocalDate from epoch millis or "yyyy-MM-dd" or "yyyy-MM-dd HH:mm:ss". */
    class FlexibleLocalDateDeserializer extends ValueDeserializer<LocalDate> {
        private static final DateTimeFormatter DATE_ONLY = DateTimeFormatter.ISO_LOCAL_DATE;
        private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

        @Override
        public LocalDate deserialize(JsonParser p, DeserializationContext ctxt) {
            if (p.currentToken() == JsonToken.VALUE_NUMBER_INT) {
                long epoch = p.getLongValue();
                return Instant.ofEpochMilli(epoch).atZone(zone).toLocalDate();
            }
            String text = p.getString().trim();
            if (text.length() > 10) {
                try {
                    return LocalDate.parse(text, DATE_TIME);
                } catch (DateTimeParseException e) {
                    // fall through
                }
            }
            try {
                return LocalDate.parse(text, DATE_ONLY);
            } catch (DateTimeParseException e) {
                long epoch = Long.parseLong(text);
                return Instant.ofEpochMilli(epoch).atZone(zone).toLocalDate();
            }
        }
    }

}
