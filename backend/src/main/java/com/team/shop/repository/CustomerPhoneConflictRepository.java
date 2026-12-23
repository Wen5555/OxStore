package com.team.shop.repository;

import com.team.shop.entity.CustomerPhoneConflict;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerPhoneConflictRepository extends JpaRepository<CustomerPhoneConflict, Long> {
    boolean existsByPhoneNormalizedAndResolvedAtIsNull(String phoneNormalized);
}
