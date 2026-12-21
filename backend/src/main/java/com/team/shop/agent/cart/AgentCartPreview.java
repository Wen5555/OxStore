package com.team.shop.agent.cart;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

/** Explicit public whitelist: a continuation link never exposes buyer or merchant credentials. */
public record AgentCartPreview(String id, @JsonProperty("line_items") JsonNode lineItems,
                               String currency, JsonNode totals, @JsonProperty("expires_at") String expiresAt) { }
