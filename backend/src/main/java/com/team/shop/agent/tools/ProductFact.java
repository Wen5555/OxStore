package com.team.shop.agent.tools;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Map;

/** Live product row exposed to the guide model and verifier. */
public record ProductFact(
        String id,
        String sku,
        String spuCode,
        String name,
        long priceCents,
        BigInteger stock,
        String category,
        String description,
        Map<String, String> attributes,
        boolean requiresCustomization,
        boolean online,
        boolean fixedPrice,
        boolean available,
        String updatedAt
) {
    public String priceYuan() {
        return BigDecimal.valueOf(priceCents, 2).toPlainString();
    }
}
