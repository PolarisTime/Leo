package com.leo.erp.common.json;

import com.leo.erp.common.validation.SnowflakeId;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.DeserializationConfig;
import tools.jackson.databind.deser.BeanDeserializerBuilder;
import tools.jackson.databind.deser.SettableBeanProperty;
import tools.jackson.databind.deser.ValueDeserializerModifier;
import tools.jackson.databind.module.SimpleModule;

import java.util.Iterator;

/**
 * 把请求体中雪花 ID 语义的 {@code Long} 字段统一收紧为「只接受十进制字符串」。
 * 判定规则：显式标注 {@link SnowflakeId}，或字段名为 {@code id} / 以 {@code Id} 结尾。
 *
 * <p>背景：全局 {@code SnowflakeSafeLongDeserializer} 为了让历史客户端平滑迁移，仍接受
 * ≤ 2^53−1 的 JSON number；但 AGENTS 明确要求「新增 API 不得接受 JSON number 形式的雪花 ID」。
 * 逐字段写 {@code @JsonDeserialize(using = SnowflakeIdStringDeserializer.class)} 容易漏写，
 * 这里用 Jackson 官方扩展点 {@link ValueDeserializerModifier} 在 bean 反序列化器构建阶段
 * 按注解统一装配 {@link SnowflakeIdStringDeserializer}：</p>
 * <ul>
 *   <li>语义落在单一位置（一个模块），DTO 只需标注 {@code @SnowflakeId} 即同时获得
 *       「正数校验（Bean Validation）+ 拒绝 JSON number（Jackson）」两种入站边界；</li>
 *   <li>非 ID 的 {@code Long}（行数、文件大小、版本号等）行为不变，仍走全局宽松反序列化；</li>
 *   <li>已显式标注 {@code @JsonDeserialize} 的字段重复装配同一反序列化器，等价且幂等。</li>
 * </ul>
 */
public class SnowflakeIdStrictModule extends SimpleModule {

    private static final long serialVersionUID = 1L;

    public SnowflakeIdStrictModule() {
        super("snowflake-id-strict-module");
        setDeserializerModifier(new SnowflakeIdStrictModifier());
    }

    static class SnowflakeIdStrictModifier extends ValueDeserializerModifier {

        private static final long serialVersionUID = 1L;

        @Override
        public BeanDeserializerBuilder updateBuilder(
                DeserializationConfig config,
                BeanDescription.Supplier beanDescRef,
                BeanDeserializerBuilder builder
        ) {
            Iterator<SettableBeanProperty> properties = builder.getProperties();
            while (properties.hasNext()) {
                SettableBeanProperty property = properties.next();
                if (requiresStringOnlyId(property)) {
                    builder.addOrReplaceProperty(
                            property.withValueDeserializer(new SnowflakeIdStringDeserializer()), true);
                }
            }
            return builder;
        }

        private boolean requiresStringOnlyId(SettableBeanProperty property) {
            Class<?> rawType = property.getType().getRawClass();
            if (rawType != Long.class && rawType != long.class) {
                return false;
            }
            if (property.getAnnotation(SnowflakeId.class) != null) {
                return true;
            }
            // 约定优于注解：请求 DTO 中名为 id 或以 Id 结尾的 Long 字段一律视为雪花 ID，
            // 统一只接受十进制字符串，避免 31 个 DTO 逐字段漏标 @SnowflakeId。
            String name = property.getName();
            return "id".equals(name) || name.endsWith("Id");
        }
    }
}
