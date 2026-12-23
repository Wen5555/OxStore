package com.team.shop.repository;

import com.team.shop.entity.PhoneIdentityLock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PhoneIdentityLockRepository extends JpaRepository<PhoneIdentityLock, String> {

    /** Creates the row if it is not there; a plain upsert, so two first-time callers do not fail on each other. */
    @Modifying
    @Query(value = "insert into phone_identity_lock (phone_normalized) values (:phone) "
            + "on duplicate key update phone_normalized = phone_normalized", nativeQuery = true)
    void ensureRow(@Param("phone") String phone);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from PhoneIdentityLock l where l.phoneNormalized = :phone")
    Optional<PhoneIdentityLock> lockRow(@Param("phone") String phone);
}
