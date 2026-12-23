package com.team.shop.agent.checkout;

import com.team.shop.dto.ApiResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Backing API for the /agent/checkout/:sessionId page (AG-028). Public and read-only: the unguessable session id only
 * shows what is being bought and its price. Changing, completing and cancelling a session stay on the ACP endpoints,
 * which need the merchant key; the browser never holds it.
 */
@RestController
public class CheckoutPreviewController {
    private final CheckoutPreviewService previews;

    public CheckoutPreviewController(CheckoutPreviewService previews) {
        this.previews = previews;
    }

    @GetMapping("/api/checkout-previews/{id}")
    public ResponseEntity<ApiResponse<CheckoutPreview>> preview(@PathVariable String id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(previews.preview(id)));
    }
}
