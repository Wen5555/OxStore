package com.team.shop.agent;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * AG-020 "日志脱敏": whatever the gateway does (accept, reject, fail), neither the real merchant key nor a wrongly
 * guessed one may reach the application log.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:agent_log_redaction_it;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=oxstore-integration-secret-0123456789abcdef",
        "shop.upload-dir=target/integration-uploads",
        "shop.admin.initial-password=Test-Pass-9931!",
        "agent.merchant-id=test-merchant", "agent.public-base-url=https://shop.example.com"})
@AutoConfigureMockMvc
class AgentLogRedactionTest {
    private static final String REAL = "REAL-KEY-do-not-log-7d41";
    private static final String WRONG = "WRONG-KEY-guess-93ab";

    /** Not in the annotation: the Spring test framework itself logs @SpringBootTest properties at TRACE. */
    @DynamicPropertySource
    static void key(DynamicPropertyRegistry registry) {
        registry.add("agent.merchant-api-key", () -> REAL);
    }

    @Autowired private MockMvc mvc;

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private Logger root;
    private Level previous;

    @BeforeEach
    void capture() {
        root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        previous = root.getLevel();
        root.setLevel(Level.ALL); // the strictest case: every debug/trace line is kept
        appender.start();
        root.addAppender(appender);
    }

    @AfterEach
    void release() {
        root.detachAppender(appender);
        root.setLevel(previous);
        appender.stop();
    }

    private String everythingLogged() {
        StringBuilder all = new StringBuilder();
        for (ILoggingEvent e : appender.list) {
            if (e.getLoggerName().startsWith("org.springframework.test") || e.getLoggerName().startsWith("org.springframework.boot.test")) {
                continue; // test-framework bookkeeping, not application behaviour
            }
            all.append(e.getFormattedMessage()).append('\n');
            if (e.getThrowableProxy() != null) all.append(e.getThrowableProxy().getMessage()).append('\n');
            if (e.getArgumentArray() != null) for (Object a : e.getArgumentArray()) all.append(a).append('\n');
        }
        return all.toString();
    }

    @Test
    void neitherTheRealNorAWrongKeyIsEverLogged() throws Exception {
        mvc.perform(get("/.well-known/acp.json").header("Authorization", "Bearer " + REAL).header("API-Version", "2026-11-19"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/agent/feed").header("Authorization", "Bearer " + REAL).header("API-Version", "2026-11-19"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/agent/feed").header("Authorization", "Bearer " + WRONG).header("API-Version", "2026-11-19"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/agent/feed").header("Authorization", "Basic " + WRONG)).andExpect(status().isUnauthorized());
        mvc.perform(post("/carts").header("Authorization", "Bearer " + REAL).header("API-Version", "2026-11-19")
                .header("Idempotency-Key", "not-a-uuid").contentType("application/json").content("{}"));
        mvc.perform(get("/api/agent/feed").header("Authorization", "Bearer " + REAL).header("API-Version", "2026-11-19")
                .param("page", "abc"));

        assertFalse(appender.list.isEmpty(), "the capture must actually see log lines");
        String logged = everythingLogged();
        assertFalse(logged.contains(REAL), "real merchant key leaked into the log");
        assertFalse(logged.contains(WRONG), "a submitted (wrong) key leaked into the log");
    }

    @Test
    void startupReportDoesNotPrintTheKeyAndFlagsBadBaseUrls() {
        new AgentDeploymentCheck(REAL, "https://shop.example.com", 1).report();
        new AgentDeploymentCheck(REAL, "http://shop.example.com", 1).report();
        new AgentDeploymentCheck("", "", 1).report();
        String logged = everythingLogged();
        assertFalse(logged.contains(REAL));
        assertTrue(logged.contains("is not an https:// URL"));
        assertTrue(logged.contains("every Agent endpoint answers 401"));
    }

    @Test
    void baseUrlRules() {
        assertNull(AgentDeploymentCheck.baseUrlProblem("https://shop.example.com"));
        assertNull(AgentDeploymentCheck.baseUrlProblem("http://localhost:8088"));
        assertEquals("is not set", AgentDeploymentCheck.baseUrlProblem(""));
        assertEquals("is not an https:// URL", AgentDeploymentCheck.baseUrlProblem("http://shop.example.com"));
        assertEquals("ends with '/' (remove it)", AgentDeploymentCheck.baseUrlProblem("https://shop.example.com/"));
    }
}
