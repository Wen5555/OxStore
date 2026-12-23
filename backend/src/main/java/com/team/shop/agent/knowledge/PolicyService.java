package com.team.shop.agent.knowledge;

import com.team.shop.domain.PolicyCategory;
import com.team.shop.entity.MerchantPolicy;
import com.team.shop.exception.BizException;
import com.team.shop.exception.NotFoundException;
import com.team.shop.exception.StateConflictException;
import com.team.shop.repository.MerchantPolicyRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/** AG-037: seller maintenance of the five policy categories. Only this service may expose drafts. */
@Service
public class PolicyService {
    private final MerchantPolicyRepository policies;

    public PolicyService(MerchantPolicyRepository policies) {
        this.policies = policies;
    }

    @Transactional(readOnly = true)
    public List<PolicyResponse> list(String categoryValue, Boolean published) {
        PolicyCategory category = parseCategory(categoryValue);
        return policies.findAllByOrderByCategoryAscIdAsc().stream()
                .filter(policy -> category == null || policy.getCategory() == category)
                .filter(policy -> published == null || policy.isPublished() == published)
                .map(PolicyResponse::from)
                .toList();
    }

    @Transactional
    public PolicyResponse create(CreatePolicyRequest request) {
        if (request == null) throw new BizException("请求体不能为空");
        PolicyCategory category = request.category();
        if (category == null) throw new BizException("政策分类不能为空");
        String title = normalizeTitle(request.title());
        requireUnique(category, title, null);
        boolean published = Boolean.TRUE.equals(request.published());
        MerchantPolicy policy = new MerchantPolicy(category, title, request.content(), published);
        try {
            return PolicyResponse.from(policies.saveAndFlush(policy));
        } catch (DataIntegrityViolationException duplicate) {
            throw new StateConflictException("同一分类下已存在同名政策，请更换标题");
        }
    }

    @Transactional
    public PolicyResponse update(Long id, UpdatePolicyRequest request) {
        if (request == null) throw new BizException("请求体不能为空");
        if (request.published() == null) throw new BizException("发布状态不能为空");
        MerchantPolicy policy = policies.findById(id)
                .orElseThrow(() -> new NotFoundException("政策不存在"));
        String title = normalizeTitle(request.title());
        requireUnique(policy.getCategory(), title, id);
        policy.edit(title, request.content(), request.published());
        try {
            return PolicyResponse.from(policies.saveAndFlush(policy));
        } catch (DataIntegrityViolationException duplicate) {
            throw new StateConflictException("同一分类下已存在同名政策，请更换标题");
        } catch (ObjectOptimisticLockingFailureException stale) {
            throw new StateConflictException("政策已被其他操作更新，请刷新后重试");
        }
    }

    @Transactional
    public void delete(Long id) {
        MerchantPolicy policy = policies.findById(id)
                .orElseThrow(() -> new NotFoundException("政策不存在"));
        policies.delete(policy);
        policies.flush();
    }

    private void requireUnique(PolicyCategory category, String title, Long currentId) {
        boolean duplicate = policies.findAllByOrderByCategoryAscIdAsc().stream()
                .anyMatch(existing -> existing.getCategory() == category
                        && existing.getTitle().equals(title)
                        && !Objects.equals(existing.getId(), currentId));
        if (duplicate) throw new StateConflictException("同一分类下已存在同名政策，请更换标题");
    }

    private static String normalizeTitle(String title) {
        return title == null ? "" : title.strip();
    }

    private static PolicyCategory parseCategory(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return PolicyCategory.valueOf(value.trim());
        } catch (IllegalArgumentException ex) {
            throw new BizException("政策分类无效");
        }
    }

    public record CreatePolicyRequest(PolicyCategory category, String title, String content, Boolean published) {
    }

    public record UpdatePolicyRequest(String title, String content, Boolean published) {
    }

    public record PolicyResponse(Long id, PolicyCategory category, String title, String content, boolean published,
                                 long version, LocalDateTime createdAt, LocalDateTime updatedAt) {
        static PolicyResponse from(MerchantPolicy policy) {
            return new PolicyResponse(policy.getId(), policy.getCategory(), policy.getTitle(), policy.getContent(),
                    policy.isPublished(), policy.getVersion(), policy.getCreatedAt(), policy.getUpdatedAt());
        }
    }
}
