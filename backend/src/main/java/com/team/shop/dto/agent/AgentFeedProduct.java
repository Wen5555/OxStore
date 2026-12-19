package com.team.shop.dto.agent;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

public record AgentFeedProduct(
        Long id,
        String sku,
        String name,
        long price,
        BigInteger stock,
        String category,
        String description,
        List<String> images,
        Map<String, String> attributes,
        boolean requiresCustomization,
        String sellingMode,
        String updatedAt) {
}
