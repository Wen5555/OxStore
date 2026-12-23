package com.team.shop.repository;

import com.team.shop.entity.AgentCartItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface AgentCartItemRepository extends JpaRepository<AgentCartItem, Long> {

    /** The lines in the order the platform sent them. */
    List<AgentCartItem> findByCartIdOrderByPositionAsc(Long cartId);

    /**
     * First half of a full replacement (PUT): remove every old line, then insert the new list in the same
     * transaction. Runs immediately, so a new line may reuse an old position or product.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AgentCartItem i where i.cartId = :cartId")
    int deleteAllByCartId(@Param("cartId") Long cartId);
}
