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
    private final AgentFeedService feed;

    public AgentFeedController(AgentFeedService feed) {
        this.feed = feed;
    }

    @GetMapping
    public AgentFeedResponse get(@RequestParam(defaultValue = "1") int page,
                                 @RequestParam(defaultValue = "50") int size) {
        if (page < 1) throw invalid("page");
        if (size < 1 || size > 100) throw invalid("size");
        return feed.page(page, size);
    }

    private AgentProtocolException invalid(String param) {
        return new AgentProtocolException(400, AgentErrorResponse.invalid("INVALID_PARAMS", "分页参数无效", "$." + param));
    }
}
