package com.team.shop.repository;

import com.team.shop.domain.PolicyCategory;
import com.team.shop.entity.MerchantPolicy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** 导购只读工具（AG-040）只用两个 {@code Published} 方法；后台维护（AG-037）才能看到草稿。 */
public interface MerchantPolicyRepository extends JpaRepository<MerchantPolicy, Long> {
    List<MerchantPolicy> findByPublishedTrueOrderByCategoryAscIdAsc();

    List<MerchantPolicy> findByPublishedTrueAndCategoryOrderByIdAsc(PolicyCategory category);

    List<MerchantPolicy> findAllByOrderByCategoryAscIdAsc();
}
