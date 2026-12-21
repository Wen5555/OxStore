package com.team.shop.entity;

import com.team.shop.exception.BizException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigInteger;
import java.util.regex.Pattern;

/**
 * Agent+ 购物车的一行（V13，AG-014）。商品名称和单价（分）是写入这一行时的快照，之后商品改价不会改变已写入的行；
 * 数量是规范的正整数文本（与订单行一致，不会丢位）。同一辆车里每个商品最多一行，行序即平台发来的顺序。
 * 车为 IN_PROGRESS 时才能写，取消后整车的行被数据库冻结。
 */
@Entity
@Table(name = "agent_cart_item", uniqueConstraints = {
        @UniqueConstraint(name = "uk_agent_cart_item_product", columnNames = {"cart_id", "product_id"}),
        @UniqueConstraint(name = "uk_agent_cart_item_position", columnNames = {"cart_id", "position"})})
public class AgentCartItem {
    /** Canonical positive integer: no sign, no leading zero, not zero. */
    private static final Pattern QUANTITY = Pattern.compile("^[1-9][0-9]*$");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "cart_id", nullable = false, updatable = false)
    private Long cartId;

    /** Zero-based index in the line_items the platform sent (used for error {@code param}s). */
    @Column(name = "position", nullable = false, updatable = false)
    private int position;

    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @Column(name = "product_name_snapshot", nullable = false, updatable = false, length = 200)
    private String productNameSnapshot;

    @Column(name = "unit_price_cents", nullable = false, updatable = false)
    private long unitPriceCents;

    @Column(nullable = false, updatable = false, columnDefinition = "LONGTEXT")
    private String quantity;

    protected AgentCartItem() {
    }

    public static AgentCartItem of(Long cartId, int position, Long productId, String productName,
                                   long unitPriceCents, String quantity) {
        if (cartId == null || productId == null) throw new BizException("购物车行必须指明购物车和商品。");
        if (position < 0) throw new BizException("行序不能为负数。");
        if (productName == null || productName.isBlank() || productName.length() > 200) {
            throw new BizException("商品名称快照不能为空且不超过 200 个字符。");
        }
        if (unitPriceCents <= 0) throw new BizException("单价必须大于 0 分。");
        if (quantity == null || !QUANTITY.matcher(quantity).matches()) throw new BizException("数量必须是正整数。");
        AgentCartItem item = new AgentCartItem();
        item.cartId = cartId;
        item.position = position;
        item.productId = productId;
        item.productNameSnapshot = productName;
        item.unitPriceCents = unitPriceCents;
        item.quantity = quantity;
        return item;
    }

    /** unit price x quantity in cents; exact for any quantity (it can exceed a long). */
    public BigInteger lineTotalCents() {
        return BigInteger.valueOf(unitPriceCents).multiply(new BigInteger(quantity));
    }

    public Long getId() { return id; }
    public Long getCartId() { return cartId; }
    public int getPosition() { return position; }
    public Long getProductId() { return productId; }
    public String getProductNameSnapshot() { return productNameSnapshot; }
    public long getUnitPriceCents() { return unitPriceCents; }
    public String getQuantity() { return quantity; }
}
