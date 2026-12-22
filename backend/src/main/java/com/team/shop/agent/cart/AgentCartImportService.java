package com.team.shop.agent.cart;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.ProductStatus;
import com.team.shop.domain.ReceiptOperationType;
import com.team.shop.domain.SellingMode;
import com.team.shop.dto.response.CartItemResponse;
import com.team.shop.dto.response.CartResponse;
import com.team.shop.entity.*;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.exception.StateConflictException;
import com.team.shop.repository.*;
import com.team.shop.security.CustomerAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * AG-026: a signed-in buyer copies a platform (ACP) cart into their own Web cart.
 *
 * <p>Only the buyer's Web cart changes. The ACP cart is read, never locked or modified, and no stock is reserved. It is
 * all or nothing: if any line cannot be taken, nothing is written and the message names every such line. Quantities are
 * added to what the buyer already has. Locks follow the Web order (customer, products by id, cart lines).
 *
 * <p>The idempotency receipt is stored as a "cart add" (the receipt table only allows the existing operation types); the
 * request hash carries the {@code agent-cart-import:} prefix, so a key used for a plain add is never mistaken for an
 * import or the other way round.
 */
@Service
public class AgentCartImportService {
    private static final String HASH_PREFIX = "agent-cart-import:";

    private final CustomerAccess access;
    private final CustomerRepository customers;
    private final ProductRepository products;
    private final CartItemRepository webCart;
    private final OperationReceiptRepository receipts;
    private final AgentCartRepository agentCarts;
    private final AgentCartItemRepository agentLines;
    private final ObjectMapper json;

    public AgentCartImportService(CustomerAccess access, CustomerRepository customers, ProductRepository products,
                                  CartItemRepository webCart, OperationReceiptRepository receipts,
                                  AgentCartRepository agentCarts, AgentCartItemRepository agentLines, ObjectMapper json) {
        this.access = access;
        this.customers = customers;
        this.products = products;
        this.webCart = webCart;
        this.receipts = receipts;
        this.agentCarts = agentCarts;
        this.agentLines = agentLines;
        this.json = json;
    }

    @Transactional
    public CartResponse importCart(String merchant, String cartId, String requestKey) {
        Long customerId = access.requireCustomerId();
        Customer customer = customers.findByIdForUpdate(customerId)
                .orElseThrow(() -> new ApiBusinessException(401, 40101, "请重新登录", null));

        // A replay answers from the receipt even if the platform cart has since been cancelled or has expired.
        String requestHash = hash(HASH_PREFIX + cartId);
        Optional<OperationReceipt> prior = receipts.findByCustomerIdAndOperationTypeAndRequestKey(
                customerId, ReceiptOperationType.CART_ADD, requestKey);
        if (prior.isPresent()) {
            if (!prior.get().getRequestHash().equals(requestHash)) {
                throw new StateConflictException("同一请求键不能用于不同请求", 40916);
            }
            return read(prior.get().getResultPayload());
        }

        AgentCart source = agentCarts.findByMerchantIdAndPublicId(merchant, cartId)
                .filter(cart -> cart.isLive(BusinessTime.now()))
                .orElseThrow(() -> new ApiBusinessException(404, 40404, "购物车不存在、已取消或已过期", null));
        List<AgentCartItem> lines = agentLines.findByCartIdOrderByPositionAsc(source.getId());
        if (lines.isEmpty()) {
            throw new ApiBusinessException(400, 40005, "购物车中没有可导入的商品", null);
        }

        Map<Long, Product> locked = new HashMap<>();
        lines.stream().map(AgentCartItem::getProductId).sorted()
                .forEach(id -> products.findByIdForUpdate(id).ifPresent(product -> locked.put(id, product)));
        Map<Long, CartItem> owned = new HashMap<>();
        for (Long productId : locked.keySet().stream().sorted().toList()) {
            webCart.findByCustomerAndProductForUpdate(customerId, productId).ifPresent(item -> owned.put(productId, item));
        }

        List<String> problems = new ArrayList<>();
        for (AgentCartItem line : lines) {
            Product product = locked.get(line.getProductId());
            String name = "商品「" + (product == null ? line.getProductNameSnapshot() : product.getName()) + "」";
            if (product == null) {
                problems.add(name + "不存在");
            } else if (product.getSellingMode() != SellingMode.FIXED_PRICE) {
                problems.add(name + "是拍卖商品，不能加入购物车");
            } else if (product.getStatus() != ProductStatus.ONLINE) {
                problems.add(name + "已下架");
            } else {
                BigInteger wanted = new BigInteger(line.getQuantity());
                CartItem existing = owned.get(line.getProductId());
                BigInteger total = existing == null ? wanted : existing.getQuantity().add(wanted);
                if (total.compareTo(product.getStock()) > 0) {
                    problems.add(name + "库存不足：当前库存 " + product.getStock() + "，本次导入 " + wanted
                            + (existing == null ? "" : "，你的购物车已有 " + existing.getQuantity()));
                }
            }
        }
        if (!problems.isEmpty()) {
            throw new ApiBusinessException(409, 40901, "未导入任何商品。" + String.join("；", problems), null);
        }

        LocalDateTime now = BusinessTime.now().truncatedTo(ChronoUnit.MICROS);
        for (AgentCartItem line : lines) {   // platform order, so new Web lines keep the order the buyer saw
            BigInteger wanted = new BigInteger(line.getQuantity());
            CartItem existing = owned.get(line.getProductId());
            if (existing == null) {
                webCart.save(new CartItem(customer, locked.get(line.getProductId()), wanted, now));
            } else {
                existing.changeQuantity(existing.getQuantity().add(wanted), now);
            }
        }
        webCart.flush();

        CartResponse result = new CartResponse(webCart.findByCustomerIdOrderByIdAsc(customerId).stream()
                .map(CartItemResponse::from).toList());
        receipts.saveAndFlush(new OperationReceipt(customer, ReceiptOperationType.CART_ADD, requestKey, requestHash,
                write(result), now));
        return result;
    }

    private String write(CartResponse result) {
        try {
            return json.writeValueAsString(result);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("无法保存导入结果", e);
        }
    }

    private CartResponse read(String payload) {
        try {
            return json.readValue(payload, CartResponse.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("导入回执内容无效", e);
        }
    }

    private static String hash(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
