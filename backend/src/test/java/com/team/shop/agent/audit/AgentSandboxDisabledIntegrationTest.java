package com.team.shop.agent.audit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.agent.llm.DeepSeekClient;
import com.team.shop.agent.llm.DeepSeekResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:sandbox_disabled_it;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=sandbox-disabled-integration-secret-0123456789",
        "shop.admin.initial-password=Test-Pass-9931!",
        "shop.upload-dir=target/sandbox-disabled-it-uploads",
        "agent.merchant-id=sandbox-disabled-it", "agent.sandbox.fault-injection-enabled=false"})
@AutoConfigureMockMvc
class AgentSandboxDisabledIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockBean DeepSeekClient deepSeek;

    private String sellerToken() throws Exception {
        MvcResult result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Test-Pass-9931!\"}"))
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
    }

    private MvcResult sandbox(String body, String token) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/admin/agent/sandbox/chat").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn();
    }

    @Test
    void faultInjectionIsForbiddenByDefaultButNormalSandboxStillWorks() throws Exception {
        String token = sellerToken();
        MvcResult fault = sandbox("{\"session_id\":\"off-1\",\"question\":\"测试\",\"fault\":\"TIMEOUT\"}", token);
        assertEquals(403, fault.getResponse().getStatus(),
                fault.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertFalse(fault.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("TIMEOUT"));

        when(deepSeek.complete(anyString(), anyString())).thenReturn(
                DeepSeekResult.success("现有资料未提供该问题的信息，暂无记录，我不会编造。", "deepseek-chat",
                        20, 10, "req-off-normal"));
        MvcResult normal = sandbox("{\"session_id\":\"off-2\",\"question\":\"你好，请介绍一下\",\"fault\":\"NONE\"}", token);
        assertEquals(200, normal.getResponse().getStatus(),
                normal.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertTrue(normal.getResponse().getContentAsString(StandardCharsets.UTF_8).contains("modelCalled"));
    }
}
