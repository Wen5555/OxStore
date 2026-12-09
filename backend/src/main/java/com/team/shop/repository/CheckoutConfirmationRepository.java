package com.team.shop.repository;

import com.team.shop.entity.CheckoutConfirmation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CheckoutConfirmationRepository extends JpaRepository<CheckoutConfirmation, Long> {

    @EntityGraph(attributePaths = {"items"})
    Optional<CheckoutConfirmation> findByToken(String token);

    /**
     * 在客户行锁内读取并锁住确认单，用于“token 是否已消费”的判定与消费标记（挑战 C）。
     * 不抓取明细：先锁定、后按需读取，避免对集合做行锁连接。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CheckoutConfirmation c where c.token = :token")
    Optional<CheckoutConfirmation> findByTokenForUpdate(@Param("token") String token);
}
