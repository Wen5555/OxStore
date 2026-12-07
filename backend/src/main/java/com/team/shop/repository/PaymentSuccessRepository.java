package com.team.shop.repository;

import com.team.shop.entity.PaymentSuccess;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentSuccessRepository extends JpaRepository<PaymentSuccess, Long> {

    /** 订单是否已有被接受的支付成功（“订单已支付，请勿重复支付”以此为准，含后来已取消/已完成）。 */
    Optional<PaymentSuccess> findByOrderId(Long orderId);

    boolean existsByOrderId(Long orderId);

    List<PaymentSuccess> findByOrderIdIn(Collection<Long> orderIds);
}
