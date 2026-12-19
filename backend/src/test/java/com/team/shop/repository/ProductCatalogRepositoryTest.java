package com.team.shop.repository;

import com.team.shop.entity.Category;
import com.team.shop.entity.Product;
import com.team.shop.exception.BizException;
import jakarta.persistence.EntityManager;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AG-013：Product 的 Agent+ 目录字段（sku / spu_code / attributes_json / requires_customization / updated_at）
 * 在 H2 上的映射检查。CHECK、ON UPDATE、旧库升级回填与重复迁移只能在 MySQL 上验证，
 * 见 scripts/verify_agent_v10_database.py。
 */
@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:oxstore_agent_catalog;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ProductCatalogRepositoryTest {
    @Autowired private EntityManager em;
    private Category leaf;
    private int sequence;

    @BeforeEach
    void category() {
        Category root = new Category("一级" + (++sequence), null);
        em.persist(root);
        leaf = new Category("二级" + sequence, root);
        em.persist(leaf);
    }

    private Product product() {
        return Product.create("商品" + (++sequence), "说明", new BigDecimal("19.99"), 5, leaf);
    }

    private Product reload(Long id) {
        em.flush();
        em.clear();
        return em.find(Product.class, id);
    }

    @Test
    void newProductGetsUniqueDefaultCodesAndNoInventedFacts() {
        Product a = product();
        Product b = product();
        em.persist(a);
        em.persist(b);
        Product loaded = reload(a.getId());

        assertTrue(loaded.getSku().startsWith("OX-"));
        assertTrue(loaded.getSpuCode().startsWith("SPU-"));
        assertNotEquals(a.getSku(), b.getSku());
        assertNotEquals(a.getSpuCode(), b.getSpuCode());
        assertEquals("{}", loaded.getAttributesJson());
        assertTrue(loaded.getAttributes().isEmpty());
        assertFalse(loaded.isRequiresCustomization());
        assertNotNull(loaded.getUpdatedAt());
    }

    @Test
    void catalogFieldsRoundTripAndKeepAttributeOrder() {
        Product p = product();
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("color", "红色");
        attrs.put("capacity", "256GB");
        p.assignCatalog("  PHONE-RED-256 ", "PHONE-X", attrs, true);
        em.persist(p);
        Product loaded = reload(p.getId());

        assertEquals("PHONE-RED-256", loaded.getSku());
        assertEquals("PHONE-X", loaded.getSpuCode());
        assertEquals(List.of("color", "capacity"), List.copyOf(loaded.getAttributes().keySet()));
        assertEquals("红色", loaded.getAttributes().get("color"));
        assertTrue(loaded.isRequiresCustomization());
    }

    @Test
    void variantsOfOneModelShareAnSpuButKeepTheirOwnSkuAndId() {
        Product red = product();
        Product blue = product();
        red.assignCatalog("PHONE-RED", "PHONE-X", Map.of("color", "红"), false);
        blue.assignCatalog("PHONE-BLUE", "PHONE-X", Map.of("color", "蓝"), false);
        em.persist(red);
        em.persist(blue);
        em.flush();

        assertNotEquals(red.getId(), blue.getId());
        assertEquals(red.getSpuCode(), blue.getSpuCode());
        assertNotEquals(red.getSku(), blue.getSku());
    }

    @Test
    void duplicateSkuIsRejectedByTheUniqueKey() {
        Product a = product();
        Product b = product();
        a.assignCatalog("SAME-SKU", "SPU-A", Map.of(), false);
        b.assignCatalog("SAME-SKU", "SPU-B", Map.of(), false);
        em.persist(a);
        // IDENTITY ids make persist() insert at once, and the EntityManager is used directly, so the
        // exception is Hibernate's own rather than Spring's DataIntegrityViolationException.
        assertThrows(ConstraintViolationException.class, () -> em.persist(b));
    }

    @Test
    void invalidCatalogInputIsRejectedBeforeAnythingIsWritten() {
        Product p = product();
        assertThrows(BizException.class, () -> p.assignCatalog(" ", "SPU", Map.of(), false));
        assertThrows(BizException.class, () -> p.assignCatalog("SKU", null, Map.of(), false));
        assertThrows(BizException.class, () -> p.assignCatalog("x".repeat(65), "SPU", Map.of(), false));
        Map<String, String> blankKey = new LinkedHashMap<>();
        blankKey.put("  ", "v");
        assertThrows(BizException.class, () -> p.assignCatalog("SKU", "SPU", blankKey, false));
        Map<String, String> nullValue = new LinkedHashMap<>();
        nullValue.put("color", null);
        assertThrows(BizException.class, () -> p.assignCatalog("SKU", "SPU", nullValue, false));
        assertTrue(p.getSku().startsWith("OX-"), "a rejected call leaves the product unchanged");
    }

    @Test
    void updatedAtMovesWhenTheRowChanges() throws InterruptedException {
        Product p = product();
        em.persist(p);
        Product first = reload(p.getId());
        LocalDateTime before = first.getUpdatedAt();
        Thread.sleep(5);

        first.updateInventoryAndCategory(java.math.BigInteger.valueOf(9), leaf, LocalDateTime.now());
        em.flush();

        assertTrue(first.getUpdatedAt().isAfter(before), "updated_at must move on every change of the row");
    }

    @Test
    void nestedAttributesAlreadyInTheDatabaseAreReportedNotCoerced() {
        Product p = product();
        em.persist(p);
        em.flush();
        em.createNativeQuery("UPDATE product SET attributes_json = '{\"a\":{\"b\":1}}' WHERE id = ?1")
                .setParameter(1, p.getId()).executeUpdate();
        Product loaded = reload(p.getId());

        assertThrows(IllegalStateException.class, loaded::getAttributes);
    }
}
