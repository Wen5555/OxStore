package com.team.shop.controller;

import com.team.shop.dto.agent.AgentFeedResponse;
import com.team.shop.exception.BizException;
import com.team.shop.service.AgentFeedService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public, read-only view of the Agent+ product Feed for the buyer-side "/agent" page.
 *
 * <p>The Feed lists only products that are already visible to every Web visitor, so it carries nothing secret; what is
 * secret is the merchant API key that guards {@code /api/agent/feed}. A browser must never hold that key, so the page
 * reads this endpoint instead. It returns exactly the same body as the Agent Feed (same service, same field names) but
 * sits on the Web security chain, needs no credential, and reports bad parameters in the Web API's error format.
 * It is GET-only and never writes anything.
 */
@RestController
@RequestMapping("/api/products/agent-feed")
public class AgentFeedPreviewController {
    private static final int MAX_SIZE = 100;

    private final AgentFeedService feed;

    public AgentFeedPreviewController(AgentFeedService feed) {
        this.feed = feed;
    }

    @GetMapping
    public AgentFeedResponse get(@RequestParam(defaultValue = "1") int page,
                                 @RequestParam(defaultValue = "50") int size) {
        if (page < 1) throw new BizException("page 须为正整数");
        if (size < 1 || size > MAX_SIZE) throw new BizException("size 须为 1.." + MAX_SIZE + " 的整数");
        return feed.page(page, size);
    }
}
