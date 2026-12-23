package com.team.shop.dto.request;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.team.shop.domain.InventoryInput;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.BizException;

import java.io.IOException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@JsonDeserialize(using = ProductUpdateRequest.Deserializer.class)
public record ProductUpdateRequest(String stock, Long category2Id, String sku, String spuCode,
                                   Map<String, String> attributes, Boolean requiresCustomization) {
    public java.math.BigInteger parsedStock() {
        return stock == null ? null : InventoryInput.parse(stock);
    }

    public boolean hasChanges() {
        return stock != null || category2Id != null || sku != null || spuCode != null
                || attributes != null || requiresCustomization != null;
    }

    public static class Deserializer extends JsonDeserializer<ProductUpdateRequest> {
        private static final Set<String> ALLOWED_FIELDS = Set.of(
                "stock", "category2Id", "sku", "spuCode", "attributes", "requiresCustomization");

        @Override
        public ProductUpdateRequest deserialize(JsonParser p, DeserializationContext context) throws IOException {
            JsonNode body = p.getCodec().readTree(p);
            if (!body.isObject()) throw new BizException("请求体必须为对象");
            Iterator<String> fields = body.fieldNames();
            while (fields.hasNext()) {
                if (!ALLOWED_FIELDS.contains(fields.next()))
                    throw new ApiBusinessException(400, 40002, "发布后只允许修改库存、二级类目和 Agent+ 商品目录信息", null);
            }

            String stock = null;
            if (body.has("stock")) {
                if (!body.get("stock").isTextual()) throw new BizException(InventoryInput.ERROR);
                stock = body.get("stock").textValue();
                InventoryInput.parse(stock);
            }

            Long category = null;
            if (body.has("category2Id")) {
                JsonNode value = body.get("category2Id");
                if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0)
                    throw new BizException("必须选择二级类目");
                category = value.longValue();
            }

            String sku = optionalText(body, "sku");
            String spuCode = optionalText(body, "spuCode");
            Map<String, String> attributes = parseAttributes(body);
            Boolean requiresCustomization = null;
            if (body.has("requiresCustomization")) {
                JsonNode value = body.get("requiresCustomization");
                if (!value.isBoolean()) throw new BizException("定制标记必须为布尔值");
                requiresCustomization = value.booleanValue();
            }

            return new ProductUpdateRequest(stock, category, sku, spuCode, attributes, requiresCustomization);
        }

        private String optionalText(JsonNode body, String field) {
            if (!body.has(field)) return null;
            JsonNode value = body.get(field);
            if (!value.isTextual()) throw new BizException(field + "必须为文本");
            return value.textValue();
        }

        private Map<String, String> parseAttributes(JsonNode body) {
            if (!body.has("attributes")) return null;
            JsonNode value = body.get("attributes");
            if (!value.isObject()) throw new BizException("商品属性必须为 JSON 对象");

            Map<String, String> attributes = new LinkedHashMap<>();
            Iterator<Map.Entry<String, JsonNode>> entries = value.fields();
            while (entries.hasNext()) {
                Map.Entry<String, JsonNode> entry = entries.next();
                if (!entry.getValue().isTextual()) {
                    throw new BizException("商品属性值必须为文本");
                }
                attributes.put(entry.getKey(), entry.getValue().textValue());
            }
            return attributes;
        }
    }
}
