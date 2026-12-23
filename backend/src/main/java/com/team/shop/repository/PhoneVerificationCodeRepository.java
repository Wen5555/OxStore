package com.team.shop.repository;

import com.team.shop.entity.PhoneVerificationCode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PhoneVerificationCodeRepository extends JpaRepository<PhoneVerificationCode, Long> {
    /** Only the newest code of a number is ever accepted. */
    Optional<PhoneVerificationCode> findFirstByPhoneNormalizedOrderByIdDesc(String phoneNormalized);

    long countByPhoneNormalizedAndCreatedAtAfter(String phoneNormalized, java.time.LocalDateTime after);
}
