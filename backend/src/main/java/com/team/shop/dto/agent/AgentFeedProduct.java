package com.team.shop.dto.agent;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/**
 * One purchasable variant in the Agent+ product Feed (agent-srs.md 5.2). Field names are the protocol's own
 * (snake_case), independent of the Web API's naming. {@code id} is a string, {@code price} is CNY in integer cents,
 * optional fields are never null (empty images are {@code []}, empty attributes {@code {}}).
 */
public record AgentFeedProduct(
        @JsonProperty("id") String id,
        @JsonProperty("sku") String sku,
        @JsonProperty("name") String name,
        @JsonProperty("price") long price,
        @JsonProperty("stock") BigInteger stock,
        @JsonProperty("category") String category,
        @JsonProperty("description") String description,
        @JsonProperty("images") List<String> images,
        @JsonProperty("attributes") Map<String, String> attributes,
        @JsonProperty("created_at") String createdAt,
        @JsonProperty("updated_at") String updatedAt) {
}
