package com.team.shop.repository;

import com.team.shop.domain.ChatAuditSource;
import com.team.shop.entity.AgentChatAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 审计查询（AG-043/045）。结果里本来就没有问题、回答和密钥，可以直接给卖家后台展示。 */
public interface AgentChatAuditLogRepository extends JpaRepository<AgentChatAuditLog, Long> {
    /** 任一条件传 null 表示不筛选；按时间倒序。 */
    @Query("""
            select a from AgentChatAuditLog a
             where (:source is null or a.source = :source)
               and (:sessionId is null or a.sessionId = :sessionId)
               and (:fallbackUsed is null or a.fallbackUsed = :fallbackUsed)
               and (:guardBlocked is null or a.guardBlocked = :guardBlocked)
             order by a.id desc
            """)
    Page<AgentChatAuditLog> search(@Param("source") ChatAuditSource source, @Param("sessionId") String sessionId,
                                   @Param("fallbackUsed") Boolean fallbackUsed,
                                   @Param("guardBlocked") Boolean guardBlocked, Pageable pageable);
}
