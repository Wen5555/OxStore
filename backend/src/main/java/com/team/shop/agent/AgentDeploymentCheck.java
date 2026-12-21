package com.team.shop.agent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * AG-020: one-line startup report on how the Agent+ gateway is configured, so a mis-set deployment is visible in the
 * log instead of only showing up as a platform-side "unreachable". It never prints the key or any part of it, and it
 * never stops the application: an unset key simply keeps every Agent endpoint closed (401).
 */
@Component
public class AgentDeploymentCheck {
    private static final Logger log = LoggerFactory.getLogger(AgentDeploymentCheck.class);

    private final boolean keyConfigured;
    private final String publicBaseUrl;
    private final int releaseStage;

    public AgentDeploymentCheck(@Value("${agent.merchant-api-key:${AGENT_MERCHANT_API_KEY:}}") String merchantApiKey,
                                @Value("${agent.public-base-url:${PLATFORM_BASE_URL:}}") String publicBaseUrl,
                                @Value("${agent.release-stage:1}") int releaseStage) {
        this.keyConfigured = merchantApiKey != null && !merchantApiKey.isBlank();
        this.publicBaseUrl = publicBaseUrl == null ? "" : publicBaseUrl.trim();
        this.releaseStage = releaseStage;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void report() {
        if (!keyConfigured) {
            log.info("Agent+ gateway: no merchant key configured (AGENT_MERCHANT_API_KEY); every Agent endpoint answers 401. stage={}",
                    releaseStage);
            return;
        }
        log.info("Agent+ gateway: merchant key configured (value hidden), stage={}, publicBaseUrl={}", releaseStage,
                publicBaseUrl.isEmpty() ? "(unset)" : publicBaseUrl);
        String problem = baseUrlProblem(publicBaseUrl);
        if (problem != null) log.warn("Agent+ gateway: PLATFORM_BASE_URL {}; the discovery document and image URLs will not be usable by the platform.", problem);
    }

    /** Null when the URL is a plain absolute HTTPS origin (local http://localhost is tolerated for development). */
    public static String baseUrlProblem(String url) {
        if (url.isEmpty()) return "is not set";
        String lower = url.toLowerCase(Locale.ROOT);
        boolean local = lower.startsWith("http://localhost") || lower.startsWith("http://127.0.0.1");
        if (!lower.startsWith("https://") && !local) return "is not an https:// URL";
        if (url.endsWith("/")) return "ends with '/' (remove it)";
        return null;
    }
}
