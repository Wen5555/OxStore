package com.team.shop.agent.llm;

/** Result of one OpenAI-compatible upstream attempt. It never carries the API key. */
public record DeepSeekResult(
        boolean attempted,
        boolean ok,
        String content,
        String provider,
        String model,
        Integer promptTokens,
        Integer completionTokens,
        String requestId,
        String failureReason
) {
    public static final String PROVIDER = "deepseek";

    public static DeepSeekResult success(String content, String model, Integer promptTokens,
                                         Integer completionTokens, String requestId) {
        return new DeepSeekResult(true, true, content, PROVIDER, model, promptTokens, completionTokens,
                requestId, null);
    }

    public static DeepSeekResult failed(boolean attempted, String model, String failureReason, String requestId) {
        return new DeepSeekResult(attempted, false, null, attempted ? PROVIDER : null, model,
                null, null, requestId, failureReason);
    }
}
