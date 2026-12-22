package com.team.shop.repository;

import com.team.shop.entity.CheckoutSession;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CheckoutSessionRepository extends JpaRepository<CheckoutSession, Long> {

    Optional<CheckoutSession> findByPublicId(String publicId);

    /** Merchant isolation: a session is only ever looked up with the merchant that owns it. */
    Optional<CheckoutSession> findByMerchantIdAndPublicId(String merchantId, String publicId);

    /** Lock order (AG-000 §6): receipt -> session -> phone/customer -> products by id ascending. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CheckoutSession s where s.publicId = :publicId")
    Optional<CheckoutSession> findByPublicIdForUpdate(@Param("publicId") String publicId);

    /** Full replacement locks the session row first, then validates products (AG-000 §6: session before products). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CheckoutSession s where s.merchantId = :merchantId and s.publicId = :publicId")
    Optional<CheckoutSession> findByMerchantIdAndPublicIdForUpdate(@Param("merchantId") String merchantId,
                                                                   @Param("publicId") String publicId);
}
