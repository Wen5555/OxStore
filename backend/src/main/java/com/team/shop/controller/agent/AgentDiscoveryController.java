package com.team.shop.controller.agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class AgentDiscoveryController {
    private final String publicBaseUrl;
    private final int releaseStage;

    public AgentDiscoveryController(@Value("${agent.public-base-url:${PLATFORM_BASE_URL:}}") String publicBaseUrl,
                                    @Value("${agent.release-stage:1}") int releaseStage) {
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.replaceAll("/+$", "");
        this.releaseStage = Math.max(1, Math.min(4, releaseStage));
    }

    @GetMapping("/.well-known/acp.json")
    public Map<String, Object> discover() {
        String base = publicBaseUrl;
        Map<String, String> endpoints = new LinkedHashMap<>();
        endpoints.put("product_feed", base + "/api/agent/feed");
        endpoints.put("carts", releaseStage >= 2 ? base + "/carts" : "");
        endpoints.put("checkout_sessions", releaseStage >= 3 ? base + "/checkout_sessions" : "");
        endpoints.put("merchant_agent", releaseStage >= 4 ? base + "/api/agent/chat" : "");
        List<String> services = new ArrayList<>(List.of("product_feed"));
        if (releaseStage >= 2) services.add("carts");
        if (releaseStage >= 3) services.add("checkout");
        if (releaseStage >= 4) services.add("merchant_agent");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", "OxStore Agent+ 商城");
        result.put("protocol", Map.of("name", "acp", "supported_versions", List.of("2026-11-19")));
        result.put("transports", List.of("rest"));
        result.put("capabilities", Map.of("services", services));
        result.put("endpoints", endpoints);
        return result;
    }

    public String publicBaseUrl() { return publicBaseUrl; }
    public int releaseStage() { return releaseStage; }
}
