package com.team.shop.repository;

import com.team.shop.domain.RefundSourceType;
import com.team.shop.entity.RefundRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RefundRecordRepository extends JpaRepository<RefundRecord, Long> {

    List<RefundRecord> findByOrderIdOrderByIdAsc(Long orderId);

    List<RefundRecord> findByOrderIdInOrderByIdAsc(Collection<Long> orderIds);

    /** 重复取消/重复登记结果时按来源读回已有退款，不二次记账（唯一键兜底）。 */
    Optional<RefundRecord> findBySourceTypeAndSourceId(RefundSourceType sourceType, Long sourceId);

    List<RefundRecord> findBySourceTypeAndSourceIdIn(RefundSourceType sourceType, Collection<Long> sourceIds);
}
