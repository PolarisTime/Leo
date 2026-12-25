package com.leo.erp.common.support;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

public class PhoneMaskSerializer extends ValueSerializer<String> {

    @Override
    public void serialize(String value, JsonGenerator gen, SerializationContext serializers) {
        if (value == null) {
            gen.writeNull();
            return;
        }
        if (value.isBlank()) {
            gen.writeString(value);
            return;
        }
        String trimmed = value.trim();
        if (trimmed.length() <= 4) {
            gen.writeString(trimmed);
            return;
        }
        if (trimmed.length() <= 7) {
            gen.writeString(trimmed.substring(0, 3) + "****");
            return;
        }
        gen.writeString(trimmed.substring(0, 3) + "****" + trimmed.substring(trimmed.length() - 4));
    }
}
