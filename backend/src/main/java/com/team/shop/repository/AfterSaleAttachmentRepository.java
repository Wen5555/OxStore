package com.team.shop.repository;

import com.team.shop.entity.AfterSaleAttachment;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AfterSaleAttachmentRepository extends JpaRepository<AfterSaleAttachment, Long> {

    List<AfterSaleAttachment> findByApplicationIdOrderByIdAsc(Long applicationId);

    List<AfterSaleAttachment> findByApplicationIdInOrderByIdAsc(Collection<Long> applicationIds);

    /**
     * 提交申请时锁住所选附件（按 ID 升序，固定加锁顺序）。调用方核对：数量一致、全部为本人上传
     * （uploader.id）、全部尚未绑定（application 为空），然后同事务 bindTo。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from AfterSaleAttachment f where f.id in :ids order by f.id asc")
    List<AfterSaleAttachment> findAllByIdInForUpdate(@Param("ids") Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from AfterSaleAttachment f where f.id = :id")
    Optional<AfterSaleAttachment> findByIdForUpdate(@Param("id") Long id);

    /** 读取内容：上传者本人、或关联申请所属订单的商家（权限由调用方判定）。 */
    @Query("select f from AfterSaleAttachment f left join fetch f.application where f.id = :id")
    Optional<AfterSaleAttachment> findByIdWithApplication(@Param("id") Long id);

    /** 孤儿上传（超过 cutoff 仍未绑定）的 ID，供定时清理；走 idx_after_sale_attachment_orphan。 */
    @Query("select f.id from AfterSaleAttachment f where f.application is null and f.uploadedAt < :cutoff "
            + "order by f.uploadedAt asc, f.id asc")
    List<Long> findOrphanIdsUploadedBefore(@Param("cutoff") LocalDateTime cutoff, Pageable pageable);
}
