package com.team.shop.entity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.exception.BizException;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reads and writes {@code product.attributes_json}: a flat JSON object whose keys are non-blank and whose
 * values are single strings (for example {@code {"color":"红色","capacity":"256GB"}}). Nested objects, arrays,
 * numbers and nulls are rejected rather than coerced, so Feed never has to guess what a value meant.
 */
final class CatalogAttributes {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<LinkedHashMap<String, Object>> OBJECT = new TypeReference<>() { };

    private CatalogAttributes() { }

    static String toJson(Map<String, String> attributes) {
        if (attributes == null || attributes.isEmpty()) return "{}";
        Map<String, String> flat = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : attributes.entrySet()) {
            String key = e.getKey() == null ? "" : e.getKey().trim();
            if (key.isEmpty()) throw new BizException("商品属性名不能为空。");
            if (e.getValue() == null) throw new BizException("商品属性“" + key + "”需要一个文本值。");
            if (flat.put(key, e.getValue()) != null) throw new BizException("商品属性名重复：" + key);
        }
        try {
            return MAPPER.writeValueAsString(flat);
        } catch (JsonProcessingException ex) {
            throw new BizException("商品属性无法保存。");
        }
    }

    static Map<String, String> fromJson(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        final Map<String, Object> raw;
        try {
            raw = MAPPER.readValue(json, OBJECT);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("product.attributes_json is not a JSON object", ex);
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            if (!(e.getValue() instanceof String value)) {
                throw new IllegalStateException("product.attributes_json must be flat string values: " + e.getKey());
            }
            out.put(e.getKey(), value);
        }
        return Collections.unmodifiableMap(out);
    }
}
