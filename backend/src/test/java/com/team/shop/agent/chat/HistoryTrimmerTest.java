package com.team.shop.agent.chat;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class HistoryTrimmerTest {
    private final HistoryTrimmer trimmer = new HistoryTrimmer();

    @Test
    void keepsTheMostRecentTenMessagesInOrder() {
        List<ChatMessage> history = IntStream.rangeClosed(1, 15)
                .mapToObj(i -> new ChatMessage(i % 2 == 0 ? "assistant" : "user", "m" + i))
                .toList();

        List<ChatMessage> trimmed = trimmer.trim(history, 10, 4000);

        assertEquals(10, trimmed.size());
        assertEquals("m6", trimmed.get(0).content());
        assertEquals("m15", trimmed.get(9).content());
    }

    @Test
    void dropsOldWholeMessagesUntilItFitsFourThousandCodePoints() {
        List<ChatMessage> history = new ArrayList<>();
        for (int i = 1; i <= 15; i++) history.add(new ChatMessage("user", "a".repeat(490) + i));

        List<ChatMessage> trimmed = trimmer.trim(history, 10, 4000);

        assertEquals(8, trimmed.size(), "ten messages would be 5000 code points, so the two oldest are dropped");
        int total = trimmed.stream().mapToInt(m -> m.content().codePointCount(0, m.content().length())).sum();
        assertEquals(3934, total);
        assertEquals("a".repeat(490) + "8", trimmed.get(0).content());
        assertEquals("a".repeat(490) + "15", trimmed.get(7).content());
    }

    @Test
    void countsCodePointsAndKeepsTheTailOfAnOverlongLatestMessage() {
        String symbols = "😀".repeat(4010);
        List<ChatMessage> trimmed = trimmer.trim(
                List.of(new ChatMessage("user", "older"), new ChatMessage("assistant", symbols)), 10, 4000);

        assertEquals(1, trimmed.size());
        assertEquals("assistant", trimmed.get(0).role());
        assertEquals(4000, trimmed.get(0).content().codePointCount(0, trimmed.get(0).content().length()));
        assertTrue(trimmed.get(0).content().endsWith("😀"));
    }

    @Test
    void handlesNullHistoryAndEmptyMessages() {
        assertTrue(trimmer.trim(null, 10, 4000).isEmpty());
        List<ChatMessage> result = trimmer.trim(
                List.of(new ChatMessage("assistant", "older"), new ChatMessage("user", "")), 10, 4000);
        assertEquals(2, result.size());
        assertEquals("", result.get(1).content());
    }
}
