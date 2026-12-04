package com.team.shop.repository;

import com.team.shop.domain.PaymentAttemptStatus;
import com.team.shop.entity.PaymentAttempt;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** 支付尝试查询。锁顺序 customer → order → payment_attempt；调用前应已持有订单行锁。 */
public interface PaymentAttemptRepository extends JpaRepository<PaymentAttempt, Long> {

    /** 幂等重放：同订单同请求键 → 原尝试（请求摘要由调用方比对）。 */
    Optional<PaymentAttempt> findByOrderIdAndRequestKey(Long orderId, String requestKey);

    List<PaymentAttempt> findByOrderIdOrderByIdAsc(Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentAttempt p where p.id = :id")
    Optional<PaymentAttempt> findByIdForUpdate(@Param("id") Long id);

    /** 锁住订单当前唯一的处理中尝试（数据库保证至多一个）。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentAttempt p where p.order.id = :orderId and p.status = :status")
    Optional<PaymentAttempt> findByOrderIdAndStatusForUpdate(@Param("orderId") Long orderId,
                                                             @Param("status") PaymentAttemptStatus status);

    default Optional<PaymentAttempt> findProcessingByOrderIdForUpdate(Long orderId) {
        return findByOrderIdAndStatusForUpdate(orderId, PaymentAttemptStatus.PROCESSING);
    }
}
