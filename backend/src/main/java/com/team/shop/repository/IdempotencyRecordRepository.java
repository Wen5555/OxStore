package com.team.shop.repository;

import com.team.shop.entity.IdempotencyRecord;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {

    Optional<IdempotencyRecord> findByMerchantIdAndHttpMethodAndResourcePathAndIdempotencyKey(
            String merchantId, String httpMethod, String resourcePath, String idempotencyKey);

    /** First lock of the Agent transaction (AG-000 §6): serialises a request and its concurrent retries. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from IdempotencyRecord r where r.merchantId = :merchantId and r.httpMethod = :method "
            + "and r.resourcePath = :path and r.idempotencyKey = :key")
    Optional<IdempotencyRecord> findScopeForUpdate(@Param("merchantId") String merchantId, @Param("method") String method,
                                                   @Param("path") String path, @Param("key") String key);

    /** Clean-up: only rows past their retention time; MySQL refuses to delete anything earlier. */
    @Modifying
    @Query("delete from IdempotencyRecord r where r.expiresAt is not null and r.expiresAt <= :now")
    int deleteExpired(@Param("now") LocalDateTime now);
}
