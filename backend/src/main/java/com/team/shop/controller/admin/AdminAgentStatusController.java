package com.team.shop.controller.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.agent.AgentDeploymentCheck;
import com.team.shop.agent.AgentSelfProbe;
import com.team.shop.agent.config.AgentProperties;
import com.team.shop.controller.agent.AgentDiscoveryController;
import com.team.shop.dto.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AG-038 / DEF-AG-001: read-only Agent+ configuration status for the seller back office.
 *
 * <p>{@code /.well-known/acp.json} needs the merchant key, which a browser must never hold, so the admin page cannot
 * read it directly. This endpoint sits on the Web chain (seller JWT, like every {@code /api/admin/**} route), builds the
 * very same discovery document server-side and adds a live self-check of the configuration. It never returns the
 * merchant key (only whether one is configured) and writes nothing.
 */
@RestController
@RequestMapping("/api/admin/agent")
public class AdminAgentStatusController {
    private static final String DISCOVERY_PATH = "/.well-known/acp.json";

    private final AgentDiscoveryController discovery;
    private final Environment environment;
    private final AgentSelfProbe selfProbe;
    private final String merchantApiKey;
    private final boolean keyConfigured;
    private final String merchantId;
    /** As configured (the self-check must see a stray trailing slash) and without trailing slashes (for building URLs). */
    private final String configuredBaseUrl;
    private final String publicBaseUrl;
    private final int releaseStage;
    private final AgentProperties agentProperties;

    public AdminAgentStatusController(AgentDiscoveryController discovery, Environment environment, ObjectMapper json,
                                      @Value("${agent.merchant-api-key:${AGENT_MERCHANT_API_KEY:}}") String merchantApiKey,
                                      @Value("${agent.merchant-id:acp-platform}") String merchantId,
                                      @Value("${agent.public-base-url:${PLATFORM_BASE_URL:}}") String publicBaseUrl,
                                      @Value("${agent.release-stage:1}") int releaseStage,
                                      AgentProperties agentProperties) {
        this.discovery = discovery;
        this.environment = environment;
        this.selfProbe = new AgentSelfProbe(json);
        this.merchantApiKey = merchantApiKey == null ? "" : merchantApiKey;
        this.keyConfigured = merchantApiKey != null && !merchantApiKey.isBlank();
        this.merchantId = merchantId == null ? "" : merchantId.trim();
        this.configuredBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim();
        this.publicBaseUrl = configuredBaseUrl.replaceAll("/+$", "");
        this.releaseStage = Math.max(1, Math.min(4, releaseStage));
        this.agentProperties = agentProperties;
    }

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status() {
        Map<String, Object> doc = discovery.discover();
        @SuppressWarnings("unchecked")
        Map<String, String> endpoints = (Map<String, String>) doc.get("endpoints");

        List<Map<String, Object>> checks = new ArrayList<>();
        checks.add(check("MERCHANT_KEY", keyConfigured,
                keyConfigured ? "商户密钥已配置（值不显示）" : "未配置 AGENT_MERCHANT_API_KEY：所有 Agent 接口都会返回 401"));
        String problem = AgentDeploymentCheck.baseUrlProblem(configuredBaseUrl);
        checks.add(check("PLATFORM_BASE_URL", problem == null,
                problem == null ? "公网入口地址格式正确" : "PLATFORM_BASE_URL " + problem));
        String feed = endpoints.get("product_feed");
        boolean feedUnderBase = !publicBaseUrl.isEmpty() && feed != null && feed.startsWith(publicBaseUrl + "/");
        checks.add(check("FEED_ENDPOINT", feedUnderBase,
                feedUnderBase ? "Feed 地址位于公网入口之下：" + feed : "Feed 地址不在公网入口之下（当前：" + feed + "）"));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("discoveryUrl", publicBaseUrl + DISCOVERY_PATH);
        result.put("publicBaseUrl", publicBaseUrl);
        result.put("releaseStage", releaseStage);
        result.put("merchantId", merchantId);
        result.put("merchantKeyConfigured", keyConfigured);
        result.put("deepseek", deepseekStatus());
        result.put("sandboxFaultInjectionEnabled", agentProperties.getSandbox().isFaultInjectionEnabled());
        result.put("allChecksPassed", checks.stream().allMatch(c -> Boolean.TRUE.equals(c.get("ok"))));
        result.put("checks", checks);
        result.put("discovery", doc);
        // Informational and kept out of allChecksPassed: it needs this service to be reachable on its own port.
        result.put("lastProbe", selfProbe.run(ownPort(), merchantApiKey, doc));
        return ApiResponse.ok(result);
    }

    /** The port the embedded server really listens on (random in tests), else the configured one. */
    private int ownPort() {
        return environment.getProperty("local.server.port", Integer.class,
                environment.getProperty("server.port", Integer.class, 8080));
    }

    private static Map<String, Object> check(String code, boolean ok, String message) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("code", code);
        c.put("ok", ok);
        c.put("message", message);
        return c;
    }

    /** Non-sensitive model status only: configured booleans, provider, model name and capped timeout. Never the key. */
    private Map<String, Object> deepseekStatus() {
        AgentProperties.DeepSeek config = agentProperties.getDeepseek();
        String key = config.getApiKey() == null ? "" : config.getApiKey().strip();
        String model = config.getModel() == null || config.getModel().isBlank()
                ? "deepseek-chat" : config.getModel().strip();
        String base = config.getBaseUrl() == null ? "" : config.getBaseUrl().strip();
        boolean baseOk = base.isEmpty() || base.matches("(?i)^https?://[^\\s/]+.*$");
        int configuredTimeout = config.getTimeoutMs() <= 0 ? 7000 : config.getTimeoutMs();
        int timeoutMs = Math.min(configuredTimeout, 7000);
        Map<String, Object> deepseek = new LinkedHashMap<>();
        deepseek.put("configured", !key.isEmpty() && baseOk);
        deepseek.put("provider", "deepseek");
        deepseek.put("model", model);
        deepseek.put("baseUrlConfigured", baseOk);
        deepseek.put("timeoutMs", timeoutMs);
        return deepseek;
    }
}
