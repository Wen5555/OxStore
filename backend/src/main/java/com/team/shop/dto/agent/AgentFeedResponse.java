package com.team.shop.dto.agent;

import java.util.List;

public record AgentFeedResponse(List<AgentFeedProduct> products, long total, int page, int size) {
}
