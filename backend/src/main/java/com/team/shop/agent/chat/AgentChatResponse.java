package com.team.shop.agent.chat;

import java.util.List;

/** ACP Chat response. {@code products} is always an array, empty when no product is involved. */
public record AgentChatResponse(String answer, List<String> products) {
}
