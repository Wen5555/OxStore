package com.team.shop.agent.cart;

import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.agent.AgentProtocol;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/carts")
public class AgentCartController {
    private final AgentCartService carts;
    public AgentCartController(AgentCartService carts) { this.carts = carts; }

    @PostMapping
    public ResponseEntity<JsonNode> create(HttpServletRequest request, @RequestBody JsonNode body) {
        return ResponseEntity.status(201).body(carts.create(merchant(request), body));
    }
    @GetMapping("/{id}")
    public JsonNode get(HttpServletRequest request, @PathVariable String id) {
        return carts.get(merchant(request), id);
    }
    @PutMapping("/{id}")
    public JsonNode replace(HttpServletRequest request, @PathVariable String id, @RequestBody JsonNode body) {
        return carts.replace(merchant(request), id, body);
    }
    @PostMapping("/{id}/cancel")
    public JsonNode cancel(HttpServletRequest request, @PathVariable String id) {
        return carts.cancel(merchant(request), id);
    }
    private String merchant(HttpServletRequest request) {
        return (String) request.getAttribute(AgentProtocol.MERCHANT_ATTRIBUTE);
    }
}
