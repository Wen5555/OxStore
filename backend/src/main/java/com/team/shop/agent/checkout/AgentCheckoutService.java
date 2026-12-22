package com.team.shop.agent.checkout;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.team.shop.agent.AgentErrorResponse;
import com.team.shop.agent.AgentProtocolException;
import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.CheckoutSessionStatus;
import com.team.shop.domain.ProductStatus;
import com.team.shop.entity.CheckoutSession;
import com.team.shop.entity.Product;
import com.team.shop.repository.CheckoutSessionRepository;
import com.team.shop.repository.ProductRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigInteger;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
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
    private final ObjectMapper json;
    private final String baseUrl;

    public AgentCheckoutService(CheckoutSessionRepository sessions, ProductRepository products, ObjectMapper json,
                                @Value("${agent.public-base-url:${PLATFORM_BASE_URL:}}") String baseUrl) {
        this.sessions = sessions;
        this.products = products;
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
