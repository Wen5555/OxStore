package com.team.shop.controller.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.team.shop.agent.AgentProtocolException;
import com.team.shop.agent.cart.AgentCartService;
import com.team.shop.dto.ApiResponse;
import com.team.shop.exception.ApiBusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * AG-027: the seller back office's Agent cart console.
 *
 * <p>The ACP routes under {@code /carts} need the merchant key, which a browser must never hold. These routes run on the
 * Web chain (seller JWT, like every {@code /api/admin/**} route) and call the same cart service in-process for the
 * configured merchant, so the rules (validation, live prices, 24 h expiry, no stock change) are exactly the platform's.
 * The buyer block is neither accepted nor returned: the console has no use for a shopper's name, phone or e-mail.
 * Errors use the Web envelope, with the protocol error code and field in {@code data}.
 */
@RestController
@RequestMapping("/api/admin/agent/carts")
public class AdminAgentCartController {
    private final AgentCartService carts;
    private final String merchant;

    public AdminAgentCartController(AgentCartService carts, @Value("${agent.merchant-id:acp-platform}") String merchant) {
        this.carts = carts;
        this.merchant = merchant.trim();
    }

    @PostMapping
    public ApiResponse<JsonNode> create(@RequestBody JsonNode body) {
        return web(() -> carts.create(merchant, linesOnly(body)));
    }

    @GetMapping("/{id}")
    public ApiResponse<JsonNode> get(@PathVariable String id) {
        return web(() -> carts.get(merchant, id));
    }

    /** Full replacement; an empty list empties the cart. The platform's buyer block is kept as it was. */
    @PutMapping("/{id}")
    public ApiResponse<JsonNode> replace(@PathVariable String id, @RequestBody JsonNode body) {
        return web(() -> carts.replace(merchant, id, linesOnly(body)));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<JsonNode> cancel(@PathVariable String id) {
        return web(() -> carts.cancel(merchant, id));
    }

    private static JsonNode linesOnly(JsonNode body) {
        if (body == null || !body.isObject()) return body;
        ObjectNode copy = body.deepCopy();
        copy.remove("buyer");
        return copy;
    }

    private static ApiResponse<JsonNode> web(Supplier<JsonNode> action) {
        try {
            JsonNode cart = action.get();
            if (cart instanceof ObjectNode object) object.remove("buyer");
            return ApiResponse.ok(cart);
        } catch (AgentProtocolException e) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("errorCode", e.getError().code());
            data.put("param", e.getError().param());
            throw new ApiBusinessException(e.getStatus(), e.getStatus() * 100 + 1, e.getMessage(), data);
        }
    }
}
