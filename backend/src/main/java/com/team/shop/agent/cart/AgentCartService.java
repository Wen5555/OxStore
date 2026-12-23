package com.team.shop.agent.cart;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.team.shop.agent.AgentErrorResponse;
import com.team.shop.agent.AgentProtocolException;
import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.ProductStatus;
import com.team.shop.entity.*;
import com.team.shop.repository.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.util.*;

/** Cart estimates only. Writes lock the cart, never Product; POST joins the gateway's receipt transaction. */
@Service
@Transactional
public class AgentCartService {
    private final AgentCartRepository carts;
    private final AgentCartItemRepository items;
    private final ProductRepository products;
    private final ObjectMapper json;
    private final String baseUrl;

    public AgentCartService(AgentCartRepository carts, AgentCartItemRepository items, ProductRepository products,
                            ObjectMapper json, @Value("${agent.public-base-url:${PLATFORM_BASE_URL:}}") String baseUrl) {
        this.carts = carts; this.items = items; this.products = products; this.json = json;
        this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
    }

    public JsonNode create(String merchant, JsonNode body) {
        List<Line> lines = validate(body, false);
        String buyer = buyer(body, "{}");
        AgentCart cart = carts.saveAndFlush(AgentCart.open("cart_" + UUID.randomUUID().toString().replace("-", ""),
                merchant, buyer, BusinessTime.now()));
        writeLines(cart, lines);
        return response(cart, lines);
    }

    public JsonNode get(String merchant, String id) {
        AgentCart cart = live(merchant, id);
        return response(cart, liveLines(cart));
    }

    /**
     * The public page behind continue_url. It reads one consistent snapshot without locking the cart row, so anyone
     * reopening the link never queues the platform's PUT or cancel behind them.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AgentCartPreview preview(String merchant, String id) {
        AgentCart found = requireLive(carts.findByMerchantIdAndPublicId(merchant, id));
        JsonNode cart = response(found, liveLines(found));
        return new AgentCartPreview(cart.path("id").asText(), cart.path("line_items"),
                cart.path("currency").asText(), cart.path("totals"), cart.path("expires_at").asText(null));
    }

    public JsonNode replace(String merchant, String id, JsonNode body) {
        AgentCart cart = live(merchant, id);
        List<Line> lines = validate(body, true);
        String buyer = buyer(body, cart.getBuyerJson());
        items.deleteAllByCartId(cart.getId()); // clears persistence context: explicitly merge the cart below
        cart.replace(buyer, BusinessTime.now());
        cart = carts.saveAndFlush(cart);
        writeLines(cart, lines);
        return response(cart, lines);
    }

    public JsonNode cancel(String merchant, String id) {
        AgentCart cart = live(merchant, id);
        List<Line> finalLines = liveLines(cart);
        JsonNode beforeCancel = response(cart, finalLines);
        // Persist the same final prices returned to the caller before V13 freezes the canceled cart's lines.
        items.deleteAllByCartId(cart.getId());
        writeLines(cart, finalLines);
        cart.cancel(BusinessTime.now());
        carts.saveAndFlush(cart);
        return beforeCancel;
    }

    private AgentCart live(String merchant, String id) {
        return requireLive(carts.findByMerchantIdAndPublicIdForUpdate(merchant, id));
    }

    private AgentCart requireLive(Optional<AgentCart> found) {
        return found.filter(cart -> cart.isLive(BusinessTime.now()))
                .orElseThrow(() -> error(404, "CART_NOT_FOUND", "购物车不存在、已取消或已过期", "cart_id"));
    }

    private record Line(Long id, String name, long cents, BigInteger quantity) { }

    private List<Line> validate(JsonNode body, boolean allowEmpty) {
        if (body == null || !body.isObject()) throw invalid("$", "请求体必须是 JSON 对象");
        JsonNode lines = body.get("line_items");
        if (lines == null || !lines.isArray() || (!allowEmpty && lines.isEmpty()))
            throw invalid("$.line_items", "创建购物车须提供非空商品明细，PUT 须提供完整数组");
        List<Line> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            String path = "$.line_items[" + i + "]";
            JsonNode line = lines.get(i);
            if (!line.isObject() || line.size() != 2 || !line.has("id") || !line.has("quantity"))
                throw invalid(path, "商品行仅接受 id 和 quantity");
            JsonNode idNode = line.get("id"), quantity = line.get("quantity");
            String idText = idNode.isTextual() || idNode.isIntegralNumber() ? idNode.asText() : "";
            Long id;
            try {
                if (!idText.matches("[1-9][0-9]*")) throw new NumberFormatException();
                id = Long.valueOf(idText);
            } catch (NumberFormatException ex) { throw invalid(path + ".id", "商品 ID 无效"); }
            if (!seen.add(id)) throw invalid(path + ".id", "商品 ID 不可重复");
            if (!quantity.isIntegralNumber() || quantity.bigIntegerValue().signum() <= 0)
                throw invalid(path + ".quantity", "数量必须是正整数");
            Product p = products.findById(id).orElseThrow(() -> error(404, "PRODUCT_NOT_FOUND", "商品 " + id + " 不存在", path + ".id"));
            if (p.isRequiresCustomization()) throw invalid(path + ".id", "定制商品 " + id + " 需回 Web 端下单");
            if (p.isAuction() || p.getStatus() != ProductStatus.ONLINE || p.getStock().compareTo(quantity.bigIntegerValue()) < 0)
                throw error(409, "STOCK_NOT_ENOUGH", "商品 " + id + " 不可售或库存不足", path + ".quantity");
            result.add(new Line(id, p.getName(), cents(p), quantity.bigIntegerValue()));
        }
        return result;
    }

    private String buyer(JsonNode body, String previous) {
        if (!body.has("buyer")) return previous;
        JsonNode buyer = body.get("buyer");
        if (!buyer.isObject()) throw invalid("$.buyer", "buyer 必须是对象，四个字段均可省略");
        Set<String> fields = Set.of("id", "name", "email", "phone");
        buyer.fields().forEachRemaining(field -> {
            if (!fields.contains(field.getKey()) || !field.getValue().isTextual())
                throw invalid("$.buyer." + field.getKey(), "buyer 仅接受 id/name/email/phone 可选字符串");
        });
        return buyer.toString();
    }

    private List<Line> liveLines(AgentCart cart) {
        return items.findByCartIdOrderByPositionAsc(cart.getId()).stream().map(item -> {
            Product p = products.findById(item.getProductId()).orElse(null);
            return new Line(item.getProductId(), p == null ? item.getProductNameSnapshot() : p.getName(),
                    p == null ? item.getUnitPriceCents() : cents(p), new BigInteger(item.getQuantity()));
        }).toList();
    }

    private long cents(Product p) { return p.getPrice().movePointRight(2).longValueExact(); }

    private void writeLines(AgentCart cart, List<Line> lines) {
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            items.save(AgentCartItem.of(cart.getId(), i, line.id(), line.name(), line.cents(), line.quantity().toString()));
        }
        items.flush();
    }

    private JsonNode response(AgentCart cart, List<Line> lines) {
        ObjectNode result = json.createObjectNode();
        result.put("id", cart.getPublicId());
        var rows = result.putArray("line_items");
        BigInteger total = BigInteger.ZERO;
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            BigInteger subtotal = BigInteger.valueOf(line.cents()).multiply(line.quantity());
            total = total.add(subtotal);
            var row = rows.addObject();
            row.put("id", "li_" + i);
            row.putObject("item").put("id", String.valueOf(line.id())).put("name", line.name()).put("unit_amount", line.cents());
            row.put("quantity", line.quantity());
            row.putArray("totals").addObject().put("type", "subtotal").put("amount", subtotal);
        }
        try { result.set("buyer", json.readTree(cart.getBuyerJson())); }
        catch (java.io.IOException ex) { throw new IllegalStateException("购物车顾客资料无法读取"); }
        result.put("currency", "CNY");
        var totals = result.putArray("totals");
        totals.addObject().put("type", "subtotal").put("amount", total);
        totals.addObject().put("type", "total").put("amount", total);
        result.put("continue_url", baseUrl + "/cart/" + cart.getPublicId());
        if (cart.getExpiresAt() != null) result.put("expires_at", BusinessTime.toIsoUtc(cart.getExpiresAt()));
        return result;
    }

    private AgentProtocolException invalid(String param, String message) { return error(400, "INVALID_PARAMS", message, param); }
    private AgentProtocolException error(int status, String code, String message, String param) {
        return new AgentProtocolException(status, AgentErrorResponse.invalid(code, message, param));
    }
}
