package com.team.shop.repository;

import com.team.shop.entity.PaymentProviderEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface PaymentProviderEventRepository extends JpaRepository<PaymentProviderEvent, Long> {

    /** 重复事件键 → 已有事件（返回已处理事实，不二次记账）。 */
    Optional<PaymentProviderEvent> findByAttemptIdAndEventKey(Long attemptId, String eventKey);

    /** 尚未被本地订单事务确认的事件 ID（后台/重启后重放用，走 idx_provider_event_pending），先取 ID 再逐单独立事务处理。 */
    @Query("select e.id from PaymentProviderEvent e where e.processedAt is null order by e.id asc")
    List<Long> findUnprocessedIds(Pageable pageable);

    List<PaymentProviderEvent> findByOrderIdOrderByIdAsc(Long orderId);
}
