package com.team.shop.agent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Typed stage-4 settings. Secrets stay in this server-side object and are never serialized into responses. */
@Component
@ConfigurationProperties(prefix = "agent")
public class AgentProperties {
    private final DeepSeek deepseek = new DeepSeek();
    private final Sandbox sandbox = new Sandbox();

    public DeepSeek getDeepseek() {
        return deepseek;
    }

    public Sandbox getSandbox() {
        return sandbox;
    }

    public static class DeepSeek {
        private String baseUrl = "https://api.deepseek.com";
        private String apiKey = "";
        private String model = "deepseek-chat";
        private int timeoutMs = 7000;

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public int getTimeoutMs() {
            return timeoutMs;
        }

        public void setTimeoutMs(int timeoutMs) {
            this.timeoutMs = timeoutMs;
        }
    }

    public static class Sandbox {
        private boolean faultInjectionEnabled;

        public boolean isFaultInjectionEnabled() {
            return faultInjectionEnabled;
        }

        public void setFaultInjectionEnabled(boolean faultInjectionEnabled) {
            this.faultInjectionEnabled = faultInjectionEnabled;
        }
    }
}
