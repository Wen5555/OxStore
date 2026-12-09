package com.team.shop.repository;

import com.team.shop.entity.AfterSaleApplication;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 售后申请查询。锁顺序：申请 customer → order → 明细/附件；结果登记 customer → order → after_sale → product。
 * 取消检查售后必须在订单行锁内调用 {@link #existsByOrderId}：申请只会在持订单锁时写入，因此锁内读到的是已提交事实。
 */
public interface AfterSaleApplicationRepository extends JpaRepository<AfterSaleApplication, Long> {

    /** 同明细是否已申请（终身，含 PENDING 与 PROCESSED）。 */
    Optional<AfterSaleApplication> findByOrderItemId(Long orderItemId);

    /** 订单是否有任一售后申请；有则整单取消返回 41006“订单已有售后申请，不可取消”。 */
    boolean existsByOrderId(Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AfterSaleApplication a where a.id = :id")
    Optional<AfterSaleApplication> findByIdForUpdate(@Param("id") Long id);

    @Query("select a from AfterSaleApplication a where a.id = :id and a.customer.id = :customerId")
    Optional<AfterSaleApplication> findByIdAndCustomerId(@Param("id") Long id, @Param("customerId") Long customerId);

    /** 订单详情 items[].afterSaleId：批量取这些订单的申请（order_item_id 唯一，一明细至多一条）。 */
    List<AfterSaleApplication> findByOrderIdIn(Collection<Long> orderIds);

    /** 商家售后列表，最新提交在前、ID 倒序稳定（走 idx_after_sale_time）。 */
    @Query(value = "select a from AfterSaleApplication a join fetch a.customer join fetch a.order "
            + "join fetch a.orderItem order by a.submittedAt desc, a.id desc",
            countQuery = "select count(a) from AfterSaleApplication a")
    Page<AfterSaleApplication> findAllForAdmin(Pageable pageable);
}
