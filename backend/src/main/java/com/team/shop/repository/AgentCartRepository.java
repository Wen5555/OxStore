package com.team.shop.repository;

import com.team.shop.entity.AgentCart;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AgentCartRepository extends JpaRepository<AgentCart, Long> {

    /** Merchant isolation: a cart is only ever looked up with the merchant that owns it. */
    Optional<AgentCart> findByMerchantIdAndPublicId(String merchantId, String publicId);

    /** For PUT and cancel: lock the cart row first, then replace or freeze it (AG-000 §6 lock order: cart before products). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from AgentCart c where c.merchantId = :merchantId and c.publicId = :publicId")
    Optional<AgentCart> findByMerchantIdAndPublicIdForUpdate(@Param("merchantId") String merchantId,
                                                             @Param("publicId") String publicId);
}
