package com.team.shop.agent.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.team.shop.agent.config.AgentProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * AG-041: OpenAI-compatible DeepSeek client. The key only lives in an Authorization header; failures are converted
 * into stable reason codes and never propagate raw upstream bodies, stack traces or credentials.
 */
@Component
public class DeepSeekClient {
    public static final int HARD_TIMEOUT_MS = 7000;
    private static final Logger log = LoggerFactory.getLogger(DeepSeekClient.class);

    /** One client for the process: each HttpClient owns a selector thread. The per-request timeout bounds a call. */
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofMillis(HARD_TIMEOUT_MS))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private final AgentProperties properties;
    private final ObjectMapper mapper;

    public DeepSeekClient(AgentProperties properties, ObjectMapper mapper) {
        this.properties = properties;
        this.mapper = mapper;
    }

    public DeepSeekResult complete(String systemPrompt, String userPrompt) {
        AgentProperties.DeepSeek config = properties.getDeepseek();
        String model = normalizeModel(config.getModel());
        String apiKey = trim(config.getApiKey());
        if (apiKey.isEmpty()) {
            return DeepSeekResult.failed(false, model, "NOT_CONFIGURED", null);
        }
        URI endpoint;
        try {
            endpoint = endpoint(config.getBaseUrl());
        } catch (IllegalArgumentException invalid) {
            return DeepSeekResult.failed(false, model, "NOT_CONFIGURED", null);
        }

        int timeoutMs = effectiveTimeoutMs();
        byte[] body;
        try {
            ObjectNode payload = mapper.createObjectNode();
            payload.put("model", model);
            ArrayNode messages = payload.putArray("messages");
            messages.addObject().put("role", "system").put("content", systemPrompt == null ? "" : systemPrompt);
            messages.addObject().put("role", "user").put("content", userPrompt == null ? "" : userPrompt);
            payload.put("temperature", 0.2);
            payload.put("stream", false);
            body = mapper.writeValueAsBytes(payload);
        } catch (Exception serializationFailure) {
            return DeepSeekResult.failed(false, model, "UPSTREAM_ERROR", null);
        }

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    .build();
        } catch (IllegalArgumentException invalidHeader) {
            return DeepSeekResult.failed(false, model, "NOT_CONFIGURED", null);
        }

        long started = System.nanoTime();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException timeout) {
            return failed("TIMEOUT", model, null, started);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return failed("UPSTREAM_ERROR", model, null, started);
        } catch (Exception transportFailure) {
            return failed("UPSTREAM_ERROR", model, null, started);
        }

        String requestId = firstNonBlank(response.headers().firstValue("x-request-id").orElse(null),
                response.headers().firstValue("x-ds-request-id").orElse(null));
        int status = response.statusCode();
        if (status == 429) return failed("RATE_LIMITED", model, requestId, started);
        if (status < 200 || status >= 300) return failed("UPSTREAM_ERROR", model, requestId, started);

        try {
            JsonNode root = mapper.readTree(response.body());
            String content = root.path("choices").path(0).path("message").path("content").asText("");
            if (content.isBlank()) return failed("UPSTREAM_ERROR", model, requestId, started);
            if (requestId == null || requestId.isBlank()) requestId = firstNonBlank(root.path("id").asText(""), null);
            Integer promptTokens = integerOrZero(root.path("usage").path("prompt_tokens"));
            Integer completionTokens = integerOrZero(root.path("usage").path("completion_tokens"));
            long elapsedMs = elapsedMs(started);
            log.debug("DeepSeek completed: model={}, elapsedMs={}, promptTokens={}, completionTokens={}, requestId={}",
                    model, elapsedMs, promptTokens, completionTokens, requestId);
            return DeepSeekResult.success(content.strip(), model, promptTokens, completionTokens, requestId);
        } catch (Exception unreadable) {
            return failed("UPSTREAM_ERROR", model, requestId, started);
        }
    }

    public int effectiveTimeoutMs() {
        int configured = properties.getDeepseek().getTimeoutMs();
        if (configured <= 0) return HARD_TIMEOUT_MS;
        return Math.min(configured, HARD_TIMEOUT_MS);
    }

    public boolean isConfigured() {
        AgentProperties.DeepSeek config = properties.getDeepseek();
        if (trim(config.getApiKey()).isEmpty()) return false;
        try {
            endpoint(config.getBaseUrl());
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    public String configuredModel() {
        return normalizeModel(properties.getDeepseek().getModel());
    }

    private DeepSeekResult failed(String reason, String model, String requestId, long started) {
        log.warn("DeepSeek degraded: provider=deepseek, model={}, reason={}, elapsedMs={}",
                model, reason, elapsedMs(started));
        return DeepSeekResult.failed(true, model, reason, requestId);
    }

    private static URI endpoint(String configuredBase) {
        String base = trim(configuredBase);
        if (base.isEmpty()) base = "https://api.deepseek.com";
        base = base.replaceAll("/+$", "");
        String target = base.endsWith("/chat/completions") ? base : base + "/chat/completions";
        URI uri = URI.create(target);
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("invalid DeepSeek base URL");
        }
        return uri;
    }

    private static String normalizeModel(String value) {
        String model = trim(value);
        return model.isEmpty() ? "deepseek-chat" : model;
    }

    private static Integer integerOrZero(JsonNode value) {
        return value.isNumber() ? Math.max(0, value.asInt()) : 0;
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) return first.strip();
        if (second != null && !second.isBlank()) return second.strip();
        return null;
    }

    private static long elapsedMs(long started) {
        return Math.max(0, (System.nanoTime() - started) / 1_000_000);
    }

    private static String trim(String value) {
        return value == null ? "" : value.strip();
    }
}
