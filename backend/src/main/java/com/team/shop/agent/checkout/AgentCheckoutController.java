package com.team.shop.agent.checkout;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.agent.AgentProtocol;
import com.team.shop.entity.CheckoutSession;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** AG-009 结算会话端点。complete/cancel 由 AG-010/AG-011 单独交付。 */
@RestController
@RequestMapping("/checkout_sessions")
public class AgentCheckoutController {
    private final AgentCheckoutService service;

    public AgentCheckoutController(AgentCheckoutService service) { this.service = service; }

    @PostMapping
    public ResponseEntity<JsonNode> create(HttpServletRequest request, @RequestBody JsonNode body) {
        CheckoutSession session = service.create(merchant(request), body);
        request.setAttribute(AgentProtocol.CHECKOUT_SESSION_ATTRIBUTE, session);
        return ResponseEntity.status(201).body(service.response(session));
    }

    @PostMapping("/{id}")
    public JsonNode update(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        CheckoutSession session = service.update(merchant(request), id, body);
        request.setAttribute(AgentProtocol.CHECKOUT_SESSION_ATTRIBUTE, session);
        return service.response(session);
    }

    @GetMapping("/{id}")
    public JsonNode get(HttpServletRequest request, @PathVariable String id) {
        return service.get(merchant(request), id);
    }

    @PostMapping("/{id}/complete")
    public JsonNode complete(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        CheckoutSession session = service.complete(merchant(request), id, body);
        request.setAttribute(AgentProtocol.CHECKOUT_SESSION_ATTRIBUTE, session);
        return service.completeResponse(session);
    }

    private String merchant(HttpServletRequest request) {
        return (String) request.getAttribute(AgentProtocol.MERCHANT_ATTRIBUTE);
    }
}
