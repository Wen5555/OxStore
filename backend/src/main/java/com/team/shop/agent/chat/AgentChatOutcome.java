package com.team.shop.agent.chat;

import com.team.shop.entity.AgentChatAuditLog;

public record AgentChatOutcome(AgentChatResponse response, AgentChatAuditLog audit) {
}
