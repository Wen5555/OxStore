package com.team.shop.agent.checkout;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.team.shop.agent.AgentErrorResponse;
import com.team.shop.agent.AgentProtocolException;
import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.CheckoutSessionStatus;
import com.team.shop.domain.MobilePhones;
import com.team.shop.domain.OrderStatus;
import com.team.shop.domain.ProductStatus;
import com.team.shop.entity.CheckoutSession;
import com.team.shop.entity.Customer;
import com.team.shop.entity.OrderDeliveryAddress;
import com.team.shop.entity.Product;
import com.team.shop.entity.ShopOrder;
import com.team.shop.exception.PhoneIdentityConflictException;
import com.team.shop.repository.CheckoutSessionRepository;
import com.team.shop.repository.ProductRepository;
import com.team.shop.repository.ShopOrderRepository;
import com.team.shop.service.PhoneIdentityService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * AG-009 结算会话创建、全量更新与查询。创建和更新只读商品：把每行单价快照固化成权威价格，不扣、不预占库存；
 * 只有后续 {@code complete}（AG-010）才原子扣减 {@code product.stock}。全量更新要求非空明细；终端会话不可再改。
 */
@Service
@Transactional
public class AgentCheckoutService {
    private final CheckoutSessionRepository sessions;
    private final ProductRepository products;
    private final ShopOrderRepository orders;
    private final PhoneIdentityService phoneIdentity;
    private final ObjectMapper json;
    private final String baseUrl;

    public AgentCheckoutService(CheckoutSessionRepository sessions, ProductRepository products,
                                ShopOrderRepository orders, PhoneIdentityService phoneIdentity, ObjectMapper json,
                                @Value("${agent.public-base-url:${PLATFORM_BASE_URL:}}") String baseUrl) {
        this.sessions = sessions;
        this.products = products;
        this.orders = orders;
        this.phoneIdentity = phoneIdentity;
        this.json = json;
        this.baseUrl = baseUrl.trim().replaceAll("/+$", "");
    }

    public CheckoutSession create(String merchant, JsonNode body) {
        if (body == null || !body.isObject()) throw invalid("$", "请求体必须是 JSON 对象");
        List<Line> lines = validateLines(body);
        String buyer = mergeBuyer("{}", body);
        CheckoutSession session = CheckoutSession.open("cs_" + UUID.randomUUID().toString().replace("-", ""),
                merchant, buyer, linesJson(lines), totalCents(lines));
        return sessions.saveAndFlush(session);
    }

    public CheckoutSession update(String merchant, String id, JsonNode body) {
        if (body == null || !body.isObject()) throw invalid("$", "请求体必须是 JSON 对象");
        CheckoutSession session = sessions.findByMerchantIdAndPublicIdForUpdate(merchant, id)
                .orElseThrow(() -> notFound());
        if (session.getStatus().isTerminal()) throw terminal();
        List<Line> lines = validateLines(body);
        session.replace(mergeBuyer(session.getBuyerJson(), body), linesJson(lines), totalCents(lines));
        return sessions.saveAndFlush(session);
    }

    public JsonNode get(String merchant, String id) {
        CheckoutSession session = sessions.findByMerchantIdAndPublicId(merchant, id)
                .orElseThrow(() -> notFound());
        return response(session);
    }

    /**
     * AG-010 完成结算：同一事务内锁会话 → 解析手机号归属 → 按商品 ID 升序加锁 → 全部校验通过后直接扣减
     * {@code product.stock} 并创建契约 A 订单（PENDING_PAYMENT），再把会话置为 COMPLETED。任一行缺货或改价整单回滚，
     * 会话保持 in_progress 可改量重试；已下单会话按 ORDER_ALREADY_EXISTS 返回原订单（不重建单）。
     */
    public CheckoutSession complete(String merchant, String id, JsonNode body) {
        if (body == null || !body.isObject()) throw invalid("$", "请求体必须是 JSON 对象");
        CheckoutSession session = sessions.findByMerchantIdAndPublicIdForUpdate(merchant, id)
                .orElseThrow(() -> notFound());
        if (session.getStatus() == CheckoutSessionStatus.COMPLETED) throw alreadyCompleted(session);
        if (session.getStatus() == CheckoutSessionStatus.CANCELED) throw canceled();

        Customer customer = resolveCustomer(requestPhone(body), sessionPhone(session));
        OrderDeliveryAddress address = parseAddress(body);
        List<SessionLine> lines = sessionLines(session);

        // Lock the products by ascending id: every row must be held before any validation or write, so two sessions
        // completing the same products in opposite orders cannot deadlock.
        Map<Long, Product> locked = new LinkedHashMap<>();
        for (Long productId : lines.stream().map(SessionLine::id).distinct().sorted().toList()) {
            products.findByIdForUpdate(productId).ifPresent(p -> locked.put(productId, p));
        }
        validateForComplete(lines, locked);

        LocalDateTime now = BusinessTime.now().truncatedTo(ChronoUnit.MICROS);
        for (SessionLine line : lines) locked.get(line.id()).deductForOrder(line.quantity(), now);

        BigDecimal total = BigDecimal.valueOf(session.getTotalCents(), 2);
        ShopOrder order = ShopOrder.createAgentOrder(UUID.randomUUID().toString(), customer, total, now,
                session.getId(), address);
        for (SessionLine line : lines) {
            Product product = locked.get(line.id());
            BigDecimal unitPrice = BigDecimal.valueOf(line.unitPriceCents(), 2);
            order.addItem(product, product.getName(), unitPrice, line.quantity(),
                    unitPrice.multiply(new BigDecimal(line.quantity())));
        }
        order.applyStatus(OrderStatus.PENDING_PAYMENT);
        orders.saveAndFlush(order);
        session.complete(order.getId(), now);
        return sessions.saveAndFlush(session);
    }

    /** The complete response: the authoritative session status plus the 4.4 {@code order} object. */
    public JsonNode completeResponse(CheckoutSession session) {
        ObjectNode result = (ObjectNode) response(session);
        result.set("order", orderJson(session, orderOf(session)));
        return result;
    }

    private AgentProtocolException alreadyCompleted(CheckoutSession session) {
        return new AgentProtocolException(409, AgentErrorResponse.orderAlreadyExists(orderJson(session, orderOf(session))));
    }

    private ShopOrder orderOf(CheckoutSession session) {
        return orders.findById(session.getOrderId())
                .orElseThrow(() -> new IllegalStateException("结算会话缺少关联订单"));
    }

    private JsonNode orderJson(CheckoutSession session, ShopOrder order) {
        ObjectNode node = json.createObjectNode();
        node.put("id", order.getOrderNo());
        node.put("checkout_session_id", session.getPublicId());
        node.put("permalink_url", baseUrl + "/me/orders/" + order.getId() + "/pay");
        return node;
    }

    private String requestPhone(JsonNode body) {
        if (!body.has("buyer")) return null;
        JsonNode buyer = body.get("buyer");
        if (!buyer.isObject()) throw invalid("$.buyer", "buyer 必须是对象");
        if (!buyer.has("phone")) return null;
        JsonNode phone = buyer.get("phone");
        if (!phone.isTextual()) throw invalid("$.buyer.phone", "phone 必须是字符串");
        return phone.asText();
    }

    private String sessionPhone(CheckoutSession session) {
        try {
            JsonNode phone = json.readTree(session.getBuyerJson()).get("phone");
            return phone != null && phone.isTextual() ? phone.asText() : null;
        } catch (Exception ex) {
            throw new IllegalStateException("结算会话买家资料无法读取", ex);
        }
    }

    private Customer resolveCustomer(String requestPhone, String sessionPhone) {
        String normalized = MobilePhones.normalize(requestPhone != null ? requestPhone : sessionPhone);
        if (normalized == null) throw invalid("$.buyer.phone", "请在对话中补充手机号");
        try {
            return phoneIdentity.resolveOrCreate(normalized);
        } catch (PhoneIdentityConflictException ex) {
            throw error(409, "INVALID_PARAMS", "该手机号的账号资料有冲突，请联系商城核实", "$.buyer.phone");
        }
    }

    private OrderDeliveryAddress parseAddress(JsonNode body) {
        if (!body.has("shipping_address")) return null;
        JsonNode shipping = body.get("shipping_address");
        if (!shipping.isObject())
            throw invalid("$.shipping_address", "shipping_address 必须是包含收件人、电话与详细地址的对象");
        String recipient = text(shipping, "recipient"), phone = text(shipping, "phone"), detail = text(shipping, "address");
        if (isBlank(recipient) || isBlank(phone) || isBlank(detail))
            throw invalid("$.shipping_address", "收货地址必须包含收件人、电话与详细地址");
        return new OrderDeliveryAddress(recipient.trim(), phone.trim(), null, detail.trim());
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isTextual() ? value.asText() : null;
    }

    private static boolean isBlank(String value) { return value == null || value.isBlank(); }

    private record SessionLine(Long id, String name, BigInteger quantity, long unitPriceCents) { }

    private List<SessionLine> sessionLines(CheckoutSession session) {
        try {
            List<SessionLine> lines = new ArrayList<>();
            for (JsonNode row : json.readTree(session.getLinesJson())) {
                lines.add(new SessionLine(Long.parseLong(row.get("id").asText()), row.path("name").asText(),
                        row.get("quantity").bigIntegerValue(), row.get("unit_price").asLong()));
            }
            return lines;
        } catch (Exception ex) {
            throw new IllegalStateException("结算会话明细无法读取", ex);
        }
    }

    private void validateForComplete(List<SessionLine> lines, Map<Long, Product> locked) {
        for (int i = 0; i < lines.size(); i++) {
            SessionLine line = lines.get(i);
            String path = "$.line_items[" + i + "]";
            Product product = locked.get(line.id());
            if (product == null)
                throw error(404, "PRODUCT_NOT_FOUND", "商品 " + line.id() + " 不存在", path + ".id");
            if (product.isRequiresCustomization())
                throw invalid(path + ".id", "定制商品 " + line.id() + " 需回 Web 端下单");
            if (product.isAuction() || product.getStatus() != ProductStatus.ONLINE
                    || product.getStock().compareTo(line.quantity()) < 0)
                throw error(409, "STOCK_NOT_ENOUGH", "商品 " + line.id() + " 下架或库存不足", path + ".quantity");
            if (cents(product) != line.unitPriceCents())
                throw error(409, "INVALID_PARAMS", "请更新会话并重新确认价格", path + ".unit_price");
        }
    }

    private AgentProtocolException canceled() {
        return error(405, "INVALID_PARAMS", "结算会话已取消，不能完成下单", "status");
    }

    /**
     * AG-011 取消结算：IN_PROGRESS → CANCELED，不扣库存、不建单；终态会话（completed/canceled）不可取消。
     * 只锁会话行，无需触碰商品或顾客。
     */
    public CheckoutSession cancel(String merchant, String id) {
        CheckoutSession session = sessions.findByMerchantIdAndPublicIdForUpdate(merchant, id)
                .orElseThrow(() -> notFound());
        if (session.getStatus().isTerminal()) throw notCancelable();
        session.cancel(BusinessTime.now().truncatedTo(ChronoUnit.MICROS));
        return sessions.saveAndFlush(session);
    }

    /** The authoritative status snapshot returned to the platform. */
    public JsonNode response(CheckoutSession session) {
        ObjectNode result = json.createObjectNode();
        result.put("id", session.getPublicId());
        result.put("status", statusText(session.getStatus()));
        result.put("currency", session.getCurrency());
        try {
            result.set("line_items", json.readTree(session.getLinesJson()));
        } catch (Exception ex) {
            throw new IllegalStateException("结算会话明细无法读取", ex);
        }
        ArrayNode totals = result.putArray("totals");
        totals.addObject().put("label", "subtotal").put("amount", session.getTotalCents());
        result.putArray("messages");
        // Protocol §4.1: an array of {rel, href}; a finished session can no longer be completed.
        ArrayNode links = result.putArray("links");
        String self = baseUrl + "/checkout_sessions/" + session.getPublicId();
        links.addObject().put("rel", "self").put("href", self);
        if (!session.getStatus().isTerminal()) {
            links.addObject().put("rel", "complete").put("href", self + "/complete");
        }
        // the buyer's read-only page (AG-028); the two links above are API addresses that need the merchant key
        links.addObject().put("rel", "continue").put("href", baseUrl + "/agent/checkout/" + session.getPublicId());
        return result;
    }

    private String statusText(CheckoutSessionStatus status) {
        return switch (status) {
            case IN_PROGRESS -> "in_progress";
            case COMPLETED -> "completed";
            case CANCELED -> "canceled";
        };
    }

    private record Line(Long id, String name, long unitPriceCents, BigInteger quantity) { }

    private List<Line> validateLines(JsonNode body) {
        JsonNode lines = body.get("line_items");
        if (lines == null || !lines.isArray() || lines.isEmpty())
            throw invalid("$.line_items", "结算会话须提供非空商品明细");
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
            } catch (NumberFormatException ex) {
                throw invalid(path + ".id", "商品 ID 无效");
            }
            if (!seen.add(id)) throw invalid(path + ".id", "商品 ID 不可重复");
            if (!quantity.isIntegralNumber() || quantity.bigIntegerValue().signum() <= 0)
                throw invalid(path + ".quantity", "数量必须是正整数");
            Product p = products.findById(id)
                    .orElseThrow(() -> error(404, "PRODUCT_NOT_FOUND", "商品 " + id + " 不存在", path + ".id"));
            if (p.isRequiresCustomization()) throw invalid(path + ".id", "定制商品 " + id + " 需回 Web 端下单");
            if (p.isAuction() || p.getStatus() != ProductStatus.ONLINE
                    || p.getStock().compareTo(quantity.bigIntegerValue()) < 0)
                throw error(409, "STOCK_NOT_ENOUGH", "商品 " + id + " 不可售或库存不足", path + ".quantity");
            result.add(new Line(id, p.getName(), cents(p), quantity.bigIntegerValue()));
        }
        return result;
    }

    /** buyer 四字段均可选；更新时按字段合并，未传的字段沿用会话值。 */
    private String mergeBuyer(String currentJson, JsonNode body) {
        if (!body.has("buyer")) return currentJson;
        JsonNode buyer = body.get("buyer");
        if (!buyer.isObject()) throw invalid("$.buyer", "buyer 必须是对象，四个字段均可省略");
        ObjectNode merged;
        try {
            merged = (ObjectNode) json.readTree(currentJson);
        } catch (Exception ex) {
            throw new IllegalStateException("结算会话买家资料无法读取", ex);
        }
        Set<String> fields = Set.of("id", "name", "email", "phone");
        for (Iterator<Map.Entry<String, JsonNode>> it = buyer.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> field = it.next();
            if (!fields.contains(field.getKey()) || !field.getValue().isTextual())
                throw invalid("$.buyer." + field.getKey(), "buyer 仅接受 id/name/email/phone 可选字符串");
            merged.set(field.getKey(), field.getValue());
        }
        return merged.toString();
    }

    private String linesJson(List<Line> lines) {
        ArrayNode array = json.createArrayNode();
        for (Line line : lines) {
            ObjectNode row = array.addObject();
            row.put("id", String.valueOf(line.id()));
            row.put("name", line.name());
            row.put("quantity", line.quantity());
            row.put("unit_price", line.unitPriceCents());
            row.put("line_total", BigInteger.valueOf(line.unitPriceCents()).multiply(line.quantity()));
        }
        return array.toString();
    }

    private long totalCents(List<Line> lines) {
        BigInteger total = BigInteger.ZERO;
        for (Line line : lines)
            total = total.add(BigInteger.valueOf(line.unitPriceCents()).multiply(line.quantity()));
        if (total.bitLength() > 63) throw invalid("$.line_items", "合计金额超出可处理范围，请减少数量");
        return total.longValueExact();
    }

    private long cents(Product p) { return p.getPrice().movePointRight(2).longValueExact(); }

    private AgentProtocolException notFound() {
        return error(404, "SESSION_NOT_FOUND", "结算会话不存在", "checkout_session_id");
    }

    private AgentProtocolException terminal() {
        return error(405, "INVALID_PARAMS", "结算会话已结束，不能再更新", "status");
    }

    private AgentProtocolException notCancelable() {
        return error(405, "SESSION_NOT_CANCELABLE", "已终态结算会话不可取消", "status");
    }

    private AgentProtocolException invalid(String param, String message) {
        return error(400, "INVALID_PARAMS", message, param);
    }

    private AgentProtocolException error(int status, String code, String message, String param) {
        return new AgentProtocolException(status, AgentErrorResponse.invalid(code, message, param));
    }
}
