package com.team.shop.repository;

import com.team.shop.domain.AgentCartStatus;
import com.team.shop.entity.AgentCart;
import com.team.shop.entity.AgentCartItem;
import com.team.shop.entity.Category;
import com.team.shop.entity.Product;
import com.team.shop.exception.BizException;
import com.team.shop.exception.StateConflictException;
import jakarta.persistence.EntityManager;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AG-014：购物车实体在 H2 上的映射检查（形状、唯一键、商户隔离、领域规则、全量替换）。
 * 触发器（取消后冻结、禁止删除）、CHECK 和外键只能在 MySQL 上验证，见 scripts/verify_agent_v13_database.py。
 */
@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:oxstore_agent_cart;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class AgentCartRepositoryTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 21, 10, 0, 0);

    @Autowired private EntityManager em;
    @Autowired private AgentCartRepository carts;
    @Autowired private AgentCartItemRepository items;
    private int sequence;

    private AgentCart cart(String merchant) {
        AgentCart c = AgentCart.open("cart_" + (++sequence), merchant, "{\"phone\":\"13800000000\"}", NOW);
        em.persist(c);
        return c;
    }

    private Product product(String name) {
        Category root = new Category("数码", null);
        em.persist(root);
        Category leaf = new Category("手机", root);
        em.persist(leaf);
        Product p = Product.create(name, "说明", new BigDecimal("19.99"), BigInteger.TEN, leaf);
        em.persist(p);
        return p;
    }

    // ------------------------------------------------------------------ cart

    @Test
    void cartRoundTripsOpensInProgressAndExpiresIn24Hours() {
        AgentCart c = cart("merchant-1");
        em.flush();
        em.clear();
        AgentCart loaded = carts.findByMerchantIdAndPublicId("merchant-1", c.getPublicId()).orElseThrow();

        assertEquals(AgentCartStatus.IN_PROGRESS, loaded.getStatus());
        assertEquals("CNY", loaded.getCurrency());
        assertEquals("{\"phone\":\"13800000000\"}", loaded.getBuyerJson());
        assertEquals(NOW.plusHours(24), loaded.getExpiresAt());
        assertEquals(NOW, loaded.getCreatedAt());
        assertNull(loaded.getCanceledAt());
    }

    @Test
    void aCartIsInvisibleToAnotherMerchant() {
        AgentCart c = cart("merchant-1");
        em.flush();
        em.clear();

        assertTrue(carts.findByMerchantIdAndPublicId("merchant-1", c.getPublicId()).isPresent());
        assertTrue(carts.findByMerchantIdAndPublicId("merchant-2", c.getPublicId()).isEmpty(), "merchant isolation");
        assertTrue(carts.findByMerchantIdAndPublicIdForUpdate("merchant-2", c.getPublicId()).isEmpty());
        assertTrue(carts.findByMerchantIdAndPublicIdForUpdate("merchant-1", c.getPublicId()).isPresent());
    }

    @Test
    void publicIdIsUnique() {
        AgentCart first = cart("merchant-1");
        em.flush();
        assertThrows(ConstraintViolationException.class, () -> em.persist(AgentCart.open(first.getPublicId(), "merchant-2", null, NOW)));
    }

    @Test
    void openRejectsBadIdentityBuyerAndTime() {
        assertThrows(BizException.class, () -> AgentCart.open("x", "m", "{}", NOW));
        assertThrows(BizException.class, () -> AgentCart.open("cart bad", "m", "{}", NOW));
        assertThrows(BizException.class, () -> AgentCart.open("cart_ok", " ", "{}", NOW));
        assertThrows(BizException.class, () -> AgentCart.open("cart_ok", "m".repeat(65), "{}", NOW));
        assertThrows(BizException.class, () -> AgentCart.open("cart_ok", "m", "[1]", NOW));
        assertThrows(BizException.class, () -> AgentCart.open("cart_ok", "m", "{oops", NOW));
        assertThrows(BizException.class, () -> AgentCart.open("cart_ok", "m", "{}", null));
        assertEquals("{}", AgentCart.open("cart_ok", "m", null, NOW).getBuyerJson(), "no buyer means an empty object");
    }

    @Test
    void expiryIsDerivedFromExpiresAt() {
        AgentCart c = AgentCart.open("cart_exp", "m", "{}", NOW);
        assertFalse(c.isExpired(NOW.plusHours(24).minusNanos(1)));
        assertTrue(c.isExpired(NOW.plusHours(24)), "expired at the instant expires_at is reached");
        assertTrue(c.isLive(NOW));
        assertFalse(c.isLive(NOW.plusHours(25)));

        c.clearExpiry();
        assertNull(c.getExpiresAt());
        assertFalse(c.isExpired(NOW.plusYears(5)), "no expiry means it never expires");
        assertTrue(c.isLive(NOW.plusYears(5)));
    }

    @Test
    void aSuccessfulReplacementRenewsTheExpiryAndBumpsTheVersion() {
        AgentCart c = cart("merchant-1");
        em.flush();
        long v0 = c.getVersion();

        c.replace("{\"name\":\"李四\"}", NOW.plusHours(10));
        em.flush();
        em.clear();
        AgentCart loaded = carts.findByMerchantIdAndPublicId("merchant-1", c.getPublicId()).orElseThrow();

        assertEquals(NOW.plusHours(34), loaded.getExpiresAt(), "renewed to 24 h after the replacement");
        assertEquals("{\"name\":\"李四\"}", loaded.getBuyerJson());
        assertEquals(v0 + 1, loaded.getVersion());
    }

    @Test
    void aRejectedReplacementLeavesTheCartUntouched() {
        AgentCart c = AgentCart.open("cart_rej", "m", "{\"a\":1}", NOW);
        assertThrows(BizException.class, () -> c.replace("[1]", NOW.plusHours(1)));
        assertEquals("{\"a\":1}", c.getBuyerJson());
        assertEquals(NOW.plusHours(24), c.getExpiresAt());
    }

    @Test
    void cancelIsTerminalAndFreezesTheDomainObject() {
        AgentCart c = cart("merchant-1");
        c.cancel(NOW.plusHours(1));
        em.flush();
        em.clear();
        AgentCart loaded = carts.findByMerchantIdAndPublicId("merchant-1", c.getPublicId()).orElseThrow();

        assertEquals(AgentCartStatus.CANCELED, loaded.getStatus());
        assertEquals(NOW.plusHours(1), loaded.getCanceledAt());
        assertFalse(loaded.isLive(NOW), "a cancelled cart is no longer readable by the platform");
        assertThrows(StateConflictException.class, () -> loaded.cancel(NOW.plusHours(2)));
        assertThrows(StateConflictException.class, () -> loaded.replace("{}", NOW.plusHours(2)));
        assertThrows(StateConflictException.class, loaded::clearExpiry);
    }

    // ------------------------------------------------------------------ lines

    @Test
    void linesRoundTripInPlatformOrderWithSnapshots() {
        AgentCart c = cart("merchant-1");
        Product a = product("手机甲");
        Product b = product("手机乙");
        em.flush();
        // written out of order on purpose: position decides the order, not the insertion sequence
        items.save(AgentCartItem.of(c.getId(), 1, b.getId(), "手机乙", 2999, "3"));
        items.save(AgentCartItem.of(c.getId(), 0, a.getId(), "手机甲", 1999, "2"));
        em.flush();
        em.clear();

        List<AgentCartItem> lines = items.findByCartIdOrderByPositionAsc(c.getId());
        assertEquals(2, lines.size());
        assertEquals(a.getId(), lines.get(0).getProductId());
        assertEquals("手机甲", lines.get(0).getProductNameSnapshot());
        assertEquals(1999, lines.get(0).getUnitPriceCents());
        assertEquals("2", lines.get(0).getQuantity());
        assertEquals(BigInteger.valueOf(3998), lines.get(0).lineTotalCents());
        assertEquals(BigInteger.valueOf(8997), lines.get(1).lineTotalCents());
    }

    @Test
    void aSnapshotDoesNotFollowLaterPriceChanges() {
        AgentCart c = cart("merchant-1");
        Product p = product("手机甲");
        em.flush();
        items.save(AgentCartItem.of(c.getId(), 0, p.getId(), p.getName(), 1999, "1"));
        em.flush();
        em.createQuery("update Product p set p.price = :price where p.id = :id").setParameter("price", new BigDecimal("1.00"))
                .setParameter("id", p.getId()).executeUpdate();
        em.clear();

        assertEquals(1999, items.findByCartIdOrderByPositionAsc(c.getId()).get(0).getUnitPriceCents());
    }

    @Test
    void aProductAppearsOnceAndAPositionIsUsedOnce() {
        AgentCart c = cart("merchant-1");
        Product a = product("手机甲");
        Product b = product("手机乙");
        em.flush();
        items.saveAndFlush(AgentCartItem.of(c.getId(), 0, a.getId(), "手机甲", 1999, "1"));

        assertThrows(Exception.class, () -> items.saveAndFlush(AgentCartItem.of(c.getId(), 1, a.getId(), "手机甲", 1999, "1")),
                "no duplicate product in one cart");
        em.clear();
        AgentCart other = cart("merchant-1");
        em.flush();
        assertThrows(Exception.class, () -> {
            items.saveAndFlush(AgentCartItem.of(other.getId(), 0, a.getId(), "手机甲", 1999, "1"));
            items.saveAndFlush(AgentCartItem.of(other.getId(), 0, b.getId(), "手机乙", 2999, "1"));
        }, "no two lines at one position");
    }

    @Test
    void sameProductMayBeInDifferentCarts() {
        AgentCart one = cart("merchant-1");
        AgentCart two = cart("merchant-2");
        Product p = product("手机甲");
        em.flush();
        items.saveAndFlush(AgentCartItem.of(one.getId(), 0, p.getId(), "手机甲", 1999, "1"));
        items.saveAndFlush(AgentCartItem.of(two.getId(), 0, p.getId(), "手机甲", 1999, "1"));
        assertEquals(1, items.findByCartIdOrderByPositionAsc(one.getId()).size());
        assertEquals(1, items.findByCartIdOrderByPositionAsc(two.getId()).size());
    }

    @Test
    void quantityMustBeACanonicalPositiveInteger() {
        for (String bad : new String[]{null, "", "0", "00", "01", "-1", "1.5", "1e3", " 1", "1 ", "٣", "+1"}) {
            assertThrows(BizException.class, () -> AgentCartItem.of(1L, 0, 1L, "n", 100, bad), "quantity '" + bad + "'");
        }
        String huge = "123456789012345678901234567890";
        AgentCartItem item = AgentCartItem.of(1L, 0, 1L, "n", 100, huge);
        assertEquals(huge, item.getQuantity(), "no digit is lost");
        assertEquals(new BigInteger(huge).multiply(BigInteger.valueOf(100)), item.lineTotalCents(), "the total is exact beyond a long");
    }

    @Test
    void lineFieldsAreValidated() {
        assertThrows(BizException.class, () -> AgentCartItem.of(null, 0, 1L, "n", 100, "1"));
        assertThrows(BizException.class, () -> AgentCartItem.of(1L, 0, null, "n", 100, "1"));
        assertThrows(BizException.class, () -> AgentCartItem.of(1L, -1, 1L, "n", 100, "1"));
        assertThrows(BizException.class, () -> AgentCartItem.of(1L, 0, 1L, " ", 100, "1"));
        assertThrows(BizException.class, () -> AgentCartItem.of(1L, 0, 1L, "n".repeat(201), 100, "1"));
        assertThrows(BizException.class, () -> AgentCartItem.of(1L, 0, 1L, "n", 0, "1"));
        assertThrows(BizException.class, () -> AgentCartItem.of(1L, 0, 1L, "n", -5, "1"));
    }

    @Test
    void fullReplacementDeletesTheOldLinesThenWritesTheNewListWithTheSamePositions() {
        AgentCart c = cart("merchant-1");
        Product a = product("手机甲");
        Product b = product("手机乙");
        em.flush();
        items.saveAndFlush(AgentCartItem.of(c.getId(), 0, a.getId(), "手机甲", 1999, "1"));
        items.saveAndFlush(AgentCartItem.of(c.getId(), 1, b.getId(), "手机乙", 2999, "1"));

        assertEquals(2, items.deleteAllByCartId(c.getId()));
        // the new list reuses position 0 and product a; this only works because the delete ran first
        items.saveAndFlush(AgentCartItem.of(c.getId(), 0, b.getId(), "手机乙", 2999, "4"));
        em.clear();

        List<AgentCartItem> lines = items.findByCartIdOrderByPositionAsc(c.getId());
        assertEquals(1, lines.size());
        assertEquals(b.getId(), lines.get(0).getProductId());
        assertEquals("4", lines.get(0).getQuantity());
    }

    @Test
    void replacingWithAnEmptyListClearsTheCart() {
        AgentCart c = cart("merchant-1");
        Product a = product("手机甲");
        em.flush();
        items.saveAndFlush(AgentCartItem.of(c.getId(), 0, a.getId(), "手机甲", 1999, "1"));

        items.deleteAllByCartId(c.getId());
        em.clear();
        assertTrue(items.findByCartIdOrderByPositionAsc(c.getId()).isEmpty());
        assertEquals(AgentCartStatus.IN_PROGRESS, carts.findById(c.getId()).orElseThrow().getStatus(), "an empty cart stays in progress");
    }
}
