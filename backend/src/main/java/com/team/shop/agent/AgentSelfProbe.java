package com.team.shop.agent;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * One loopback request to this very service's discovery document, made with the merchant key and the protocol version,
 * to show the seller that the Agent gateway really answers (authentication, version check, routing) and serves the same
 * document the admin page shows.
 *
 * <p>Safety: the target is fixed ({@code http://127.0.0.1:<own port>/.well-known/acp.json}), never taken from a request
 * or from configuration; redirects are not followed; the key goes only to loopback; the result carries only a status
 * number, a time and a fixed sentence (no exception text, URL, header or body, so nothing secret can leak through it);
 * nothing is written and no order or stock is touched.
 */
public class AgentSelfProbe {
    public static final String PATH = "/.well-known/acp.json";

    /** {@code httpStatus} is null when no response came back; {@code checkedAt} is UTC ISO-8601. */
    public record Result(boolean success, Integer httpStatus, String checkedAt, String message) { }

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final ObjectMapper json;

    public AgentSelfProbe(ObjectMapper json) {
        this.json = json;
    }

    public Result run(int port, String merchantKey, Map<String, Object> expectedDocument) {
        String checkedAt = Instant.now().toString();
        if (merchantKey == null || merchantKey.isBlank()) {
            return new Result(false, null, checkedAt, "商户密钥未配置，无法自检");
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + PATH))
                    .timeout(Duration.ofSeconds(3))
                    .header("Authorization", "Bearer " + merchantKey.trim())
                    .header("API-Version", AgentProtocol.API_VERSION).GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status != 200) {
                return new Result(false, status, checkedAt, "本机发现接口没有返回 200，请检查商户密钥与协议版本配置");
            }
            boolean same = json.valueToTree(expectedDocument).equals(json.readTree(response.body()));
            return new Result(same, status, checkedAt,
                    same ? "本机发现接口鉴权通过，返回的文档与上方一致" : "本机发现接口返回的文档与上方不一致");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new Result(false, null, checkedAt, "自检被中断");
        } catch (Exception ex) {
            // Deliberately no exception text: it can contain the URL or upstream content.
            return new Result(false, null, checkedAt, "本机发现接口自检失败，请确认服务正常运行");
        }
    }
}
