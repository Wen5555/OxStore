package com.team.shop.repository;

import com.team.shop.domain.LogisticsStatus;
import com.team.shop.entity.OrderLogistics;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OrderLogisticsRepository extends JpaRepository<OrderLogistics, Long> {

    @Query("select l from OrderLogistics l join fetch l.carrier where l.order.id = :orderId")
    Optional<OrderLogistics> findByOrderIdWithCarrier(@Param("orderId") Long orderId);

    @Query("select l from OrderLogistics l join fetch l.carrier where l.order.id in :orderIds")
    List<OrderLogistics> findByOrderIdInWithCarrier(@Param("orderIds") List<Long> orderIds);

    /** 更正运单号：订单行锁之后再锁物流行。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from OrderLogistics l where l.order.id = :orderId")
    Optional<OrderLogistics> findByOrderIdForUpdate(@Param("orderId") Long orderId);

    /** 模拟器候选：尚未签收的物流行 ID，逐行独立事务推进（不整批长事务）。 */
    @Query("select l.id from OrderLogistics l where l.status is null or l.status <> :delivered order by l.id asc")
    List<Long> findUndeliveredIds(@Param("delivered") LogisticsStatus delivered, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from OrderLogistics l where l.id = :id")
    Optional<OrderLogistics> findByIdForUpdate(@Param("id") Long id);

    @Query("select l.order.id from OrderLogistics l where l.id = :id")
    Optional<Long> findOrderIdById(@Param("id") Long id);
}
