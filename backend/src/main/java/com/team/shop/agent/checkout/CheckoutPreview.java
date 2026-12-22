package com.team.shop.agent.checkout;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigInteger;
import java.util.List;

/**
 * Explicit public whitelist: no buyer, address, order number or ACP link ever reaches this page. Amounts are integer
 * cents and quantities integers, as on the ACP side.
 */
public record CheckoutPreview(String id, String status, String currency,
                              @JsonProperty("line_items") List<Line> lineItems, List<Total> totals) {

    public record Line(String id, String name, BigInteger quantity,
                       @JsonProperty("unit_price") BigInteger unitPrice,
                       @JsonProperty("line_total") BigInteger lineTotal) { }

    public record Total(String label, long amount) { }
}
