package com.team.shop;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * C-039：可信代理下的“安全请求”识别（支付写入口依赖 request.isSecure()）。
 * 使用真实嵌入式 Tomcat 和真实 TCP 连接，不用 MockMvc：RemoteIpValve 只在 Tomcat 层生效。
 * 测试里直连对端恒为 127.0.0.1，因此通过 internal-proxies 是否覆盖回环地址来模拟“来自可信代理”
 * 与“来自不可信来源”两种情况。
 */
class TrustedProxyHttpsIntegrationTest {

    private static final String P_JWT = "shop.jwt.secret=challenge-c-r5-secret-0123456789abcdef";
    private static final String P_ADMIN = "shop.admin.initial-password=ChallengeC-Password8";
    private static final String P_JOBS = "shop.challenge-c.jobs.initial-delay-ms=3600000";
    private static final String P_SIM = "shop.challenge-c.logistics-simulator.initial-delay-ms=3600000";
    private static final String P_CLEAN = "shop.after-sale.cleanup.initial-delay-ms=3600000";

    /** 仅本测试可见：返回 Tomcat 看到的 request.isSecure()；不被组件扫描，不进入其他测试上下文。 */
    @TestConfiguration
    static class SecureProbe {
        @Bean
        RouterFunction<ServerResponse> secureProbeRoute() {
            return RouterFunctions.route()
                    .GET("/c039-secure-probe", request ->
                            ServerResponse.ok().body(String.valueOf(request.servletRequest().isSecure())))
                    .build();
        }
    }

    static String probe(int port, String forwardedProto) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + "/c039-secure-probe"));
        if (forwardedProto != null) {
            builder.header("X-Forwarded-Proto", forwardedProto);
        }
        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(builder.GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), "probe route must be reachable without auth");
        return response.body();
    }

    static void database(DynamicPropertyRegistry properties, String name) {
        properties.add("spring.datasource.url",
                () -> "jdbc:h2:mem:" + name + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        properties.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        properties.add("spring.datasource.username", () -> "sa");
        properties.add("spring.datasource.password", () -> "");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        properties.add("shop.upload-dir", () -> Path.of(System.getProperty("java.io.tmpdir"),
                "oxstore-c039-" + UUID.randomUUID()).toString());
    }

    /** 默认配置：回环地址属于内网段，被视为可信代理。 */
    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
            properties = {P_JWT, P_ADMIN, P_JOBS, P_SIM, P_CLEAN})
    @org.springframework.context.annotation.Import(SecureProbe.class)
    class FromTrustedProxy {
        @LocalServerPort int port;
        @Value("${payment.require-https}") boolean requireHttps;

        @DynamicPropertySource
        static void db(DynamicPropertyRegistry registry) {
            database(registry, "c039trusted");
        }

        @Test
        void defaultsRequireHttps() {
            assertEquals(true, requireHttps, "payment.require-https must default to true");
        }

        @Test
        void trustedProxyHttpsHeaderIsHonoured() throws Exception {
            assertEquals("true", probe(port, "https"));
        }

        @Test
        void trustedProxyHttpHeaderOrNoHeaderStaysInsecure() throws Exception {
            assertEquals("false", probe(port, "http"));
            assertEquals("false", probe(port, null));
        }
    }

    /** internal-proxies 不覆盖直连对端：伪造的 X-Forwarded-Proto 必须被忽略。 */
    @Nested
    @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
            properties = {P_JWT, P_ADMIN, P_JOBS, P_SIM, P_CLEAN,
                    "server.tomcat.remoteip.internal-proxies=10\\.99\\.99\\.99"})
    @org.springframework.context.annotation.Import(SecureProbe.class)
    class FromUntrustedPeer {
        @LocalServerPort int port;

        @DynamicPropertySource
        static void db(DynamicPropertyRegistry registry) {
            database(registry, "c039untrusted");
        }

        @Test
        void forgedHttpsHeaderIsIgnored() throws Exception {
            assertEquals("false", probe(port, "https"));
        }
    }
}
