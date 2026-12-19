package com.team.shop.repository;

import com.team.shop.domain.ContractVersion;
import com.team.shop.domain.OrderStatus;
import com.team.shop.entity.ShopOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.EntityGraph;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ShopOrderRepository extends JpaRepository<ShopOrder, Long> {

    Optional<ShopOrder> findByOrderNo(String orderNo);

    @Query("select o.customer.id from ShopOrder o where o.id = :id")
    Optional<Long> findCustomerIdById(@Param("id") Long id);

    /** 锁顺序 customer → operation_receipt → order → product…，调用前应已持有客户锁。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ShopOrder o where o.id = :id")
    Optional<ShopOrder> findByIdForUpdate(@Param("id") Long id);

    /**
     * 到期扫描候选（挑战 C 与 Agent）：给定契约（C、A，不含只读的历史 B）、处于给定未付状态（PLACED/PENDING_PAYMENT）
     * 且 createdAt 不晚于 cutoff 的订单 ID，最早在前（走 idx_shop_order_status_time）。cutoff = 服务端当前时间 − 24 小时；
     * 只取 ID，调用方逐单开独立事务、锁内重读并按“已付则绝不取消”再判定，不整批长事务锁客户。
     */
    @Query("select o.id from ShopOrder o where o.contractVersion in :contracts and o.status in :statuses "
            + "and o.createdAt <= :cutoff order by o.createdAt asc, o.id asc")
    List<Long> findDueUnpaidOrderIds(@Param("contracts") Collection<ContractVersion> contracts,
                                     @Param("statuses") Collection<OrderStatus> statuses,
                                     @Param("cutoff") LocalDateTime cutoff, Pageable pageable);

    /** 客户订单历史，时间倒序、ID 倒序稳定（走 idx_shop_order_customer_time） */
    Page<ShopOrder> findByCustomerIdOrderByCreatedAtDescIdDesc(Long customerId, Pageable pageable);

    /** 商家全站订单（走 idx_shop_order_time） */
    Page<ShopOrder> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);

    @Query(value = "select o.id from ShopOrder o where o.customer.id = :customerId "
            + "order by o.createdAt desc, o.id desc",
            countQuery = "select count(o) from ShopOrder o where o.customer.id = :customerId")
    Page<Long> findCustomerOrderIds(@Param("customerId") Long customerId, Pageable pageable);

    @Query(value = "select o.id from ShopOrder o order by o.createdAt desc, o.id desc",
            countQuery = "select count(o) from ShopOrder o")
    Page<Long> findAllOrderIds(Pageable pageable);

    @EntityGraph(attributePaths = {"customer", "items", "items.product"})
    @Query("select distinct o from ShopOrder o where o.id in :ids")
    List<ShopOrder> findAllWithItemsByIdIn(@Param("ids") Collection<Long> ids);

    @EntityGraph(attributePaths = {"customer", "items", "items.product"})
    @Query("select distinct o from ShopOrder o where o.id = :id")
    Optional<ShopOrder> findByIdWithItems(@Param("id") Long id);
}
