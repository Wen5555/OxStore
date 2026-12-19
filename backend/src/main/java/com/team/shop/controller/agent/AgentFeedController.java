package com.team.shop.controller.agent;

import com.team.shop.dto.agent.AgentFeedResponse;
import com.team.shop.agent.AgentErrorResponse;
import com.team.shop.agent.AgentProtocolException;
import com.team.shop.service.AgentFeedService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/agent/feed")
public class AgentFeedController {
    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_SIZE = 50;
    private static final int MAX_SIZE = 100;

    private final AgentFeedService feed;

    public AgentFeedController(AgentFeedService feed) {
        this.feed = feed;
    }

    /**
     * The parameters are read as text so that a non-numeric value is answered with the Agent error object
     * (400 INVALID_PARAMS, param = page or size) instead of the Web API's generic type-mismatch response.
     */
    @GetMapping
    public AgentFeedResponse get(@RequestParam(required = false) String page, @RequestParam(required = false) String size) {
        int p = positiveInt(page, DEFAULT_PAGE, "page", "page 须为正整数");
        int s = positiveInt(size, DEFAULT_SIZE, "size", "size 须为 1.." + MAX_SIZE + " 的整数");
        if (s > MAX_SIZE) throw invalid("size", "size 须为 1.." + MAX_SIZE + " 的整数");
        return feed.page(p, s);
    }

    private int positiveInt(String value, int fallback, String param, String message) {
        if (value == null) return fallback;
        try {
            int parsed = Integer.parseInt(value.trim());
            if (parsed < 1) throw invalid(param, message);
            return parsed;
        } catch (NumberFormatException ex) {
            throw invalid(param, message);
        }
    }

    private AgentProtocolException invalid(String param, String message) {
        return new AgentProtocolException(400, AgentErrorResponse.invalid("INVALID_PARAMS", message, param));
    }
}
