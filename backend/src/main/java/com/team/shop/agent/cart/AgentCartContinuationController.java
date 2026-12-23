package com.team.shop.agent.cart;

import com.team.shop.dto.ApiResponse;
import com.team.shop.dto.request.ChallengeBRequestParser;
import com.team.shop.dto.response.CartResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Backing API for R3's /cart/:cartId page. Reading the estimate is public; importing it into a Web cart needs the buyer's
 * own JWT (SecurityConfig), and the link alone never grants any write authority.
 */
@RestController
public class AgentCartContinuationController {
    private final AgentCartService carts;
    private final AgentCartImportService imports;
    private final String merchant;

    public AgentCartContinuationController(AgentCartService carts, AgentCartImportService imports,
                                           @Value("${agent.merchant-id:acp-platform}") String merchant) {
        this.carts = carts;
        this.imports = imports;
        this.merchant = merchant.trim();
    }

    @GetMapping("/api/cart-previews/{id}")
    public ResponseEntity<ApiResponse<AgentCartPreview>> preview(@PathVariable String id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(carts.preview(merchant, id)));
    }

    @PostMapping("/api/cart-previews/{id}/import")
    public ApiResponse<CartResponse> importCart(@PathVariable String id,
                                                @RequestHeader(value = "Idempotency-Key", required = false) String requestKey) {
        return ApiResponse.ok("已导入 Web 购物车",
                imports.importCart(merchant, id, ChallengeBRequestParser.requireIdempotencyKey(requestKey)));
    }
}
