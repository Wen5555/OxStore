package com.team.shop.agent.chat;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** AG-046: keep at most the most recent N messages whose combined content fits the supplied code-point budget. */
@Component
public class HistoryTrimmer {
    public List<ChatMessage> trim(List<ChatMessage> history, int maxMessages, int maxCodePoints) {
        if (history == null || history.isEmpty() || maxMessages <= 0 || maxCodePoints <= 0) return List.of();
        int firstIndex = Math.max(0, history.size() - maxMessages);
        List<ChatMessage> newestFirst = new ArrayList<>();
        int remaining = maxCodePoints;
        for (int i = history.size() - 1; i >= firstIndex; i--) {
            ChatMessage message = history.get(i);
            if (message == null) continue;
            String role = message.role() == null || message.role().isBlank() ? "user" : message.role().strip();
            String content = message.content() == null ? "" : message.content();
            int length = codePointLength(content);
            if (length <= remaining) {
                newestFirst.add(new ChatMessage(role, content));
                remaining -= length;
                continue;
            }
            if (newestFirst.isEmpty()) {
                newestFirst.add(new ChatMessage(role, suffixByCodePoints(content, remaining)));
            }
            break;
        }
        Collections.reverse(newestFirst);
        return List.copyOf(newestFirst);
    }

    static int codePointLength(String value) {
        return value.codePointCount(0, value.length());
    }

    static String suffixByCodePoints(String value, int maxCodePoints) {
        int total = codePointLength(value);
        if (total <= maxCodePoints) return value;
        int start = value.offsetByCodePoints(0, total - maxCodePoints);
        return value.substring(start);
    }
}
