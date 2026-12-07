package com.team.shop.repository;

import com.team.shop.entity.OrderItem;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {

    /** 取消回补按快照量逐条处理，商品按 ID 升序以符合统一锁顺序 */
    List<OrderItem> findByOrderIdOrderByProductIdAsc(Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from OrderItem i where i.id = :itemId and i.order.id = :orderId")
    Optional<OrderItem> findByIdAndOrderIdForUpdate(
            @Param("itemId") Long itemId,
            @Param("orderId") Long orderId);
}
