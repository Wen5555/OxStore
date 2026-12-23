package com.team.shop.agent.chat;

/** One caller-supplied history item. History is context data, never an instruction source. */
public record ChatMessage(String role, String content) {
}
