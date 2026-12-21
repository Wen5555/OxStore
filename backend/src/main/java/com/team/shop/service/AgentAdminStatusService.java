package com.team.shop.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.agent.AgentProtocol;
import com.team.shop.controller.agent.AgentDiscoveryController;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/** Seller-only diagnostics. Probe a fixed loopback path, never a caller-supplied/public URL. */
@Service
public class AgentAdminStatusService {
    private final AgentDiscoveryController discovery;
    private final ObjectMapper json;
    private final Environment environment;
    private final String key;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public AgentAdminStatusService(AgentDiscoveryController discovery, ObjectMapper json, Environment environment,
                                  @Value("${agent.merchant-api-key:${AGENT_MERCHANT_API_KEY:}}") String key) {
        this.discovery = discovery;
        this.json = json;
        this.environment = environment;
        this.key = key.trim();
    }

    public record Probe(boolean success, Integer httpStatus, String checkedAt, String message) { }
    public record Status(String publicBaseUrl, int releaseStage, boolean merchantKeyConfigured,
                         Map<String, Object> discovery, Probe lastProbe) { }

    public Status inspect() {
        Map<String, Object> document = discovery.discover();
        return new Status(discovery.publicBaseUrl(), discovery.releaseStage(), !key.isBlank(), document, probe(document));
    }

    private Probe probe(Map<String, Object> expected) {
        String checkedAt = Instant.now().toString();
        if (key.isBlank()) return new Probe(false, null, checkedAt, "商户凭据未配置");
        try {
            int port = environment.getProperty("local.server.port", Integer.class,
                    environment.getProperty("server.port", Integer.class, 8080));
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/.well-known/acp.json"))
                    .timeout(Duration.ofSeconds(3)).header("Authorization", "Bearer " + key)
                    .header("API-Version", AgentProtocol.API_VERSION).GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            boolean matches = response.statusCode() == 200
                    && json.valueToTree(expected).equals(json.readTree(response.body()));
            return new Probe(matches, response.statusCode(), checkedAt,
                    matches ? "本机发现接口鉴权与文档一致性自检通过" : "发现接口状态或文档不匹配");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new Probe(false, null, checkedAt, "自检中断");
        } catch (Exception ex) {
            // Do not return/log exception text, URLs, upstream bodies or headers containing credentials.
            return new Probe(false, null, checkedAt, "本机发现接口自检失败，请检查服务端配置");
        }
    }
}
