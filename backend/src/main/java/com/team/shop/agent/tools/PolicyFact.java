package com.team.shop.agent.tools;

import com.team.shop.domain.PolicyCategory;

import java.time.LocalDateTime;

/** Published merchant policy fact. Draft rows are never converted into this DTO. */
public record PolicyFact(Long id, PolicyCategory category, String title, String content, long version,
                         LocalDateTime updatedAt) {
}
