package com.team.shop.agent.checkout;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.agent.AgentErrorResponse;
import com.team.shop.agent.AgentProtocolException;
import com.team.shop.entity.CheckoutSession;
import com.team.shop.repository.CheckoutSessionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Reads one of this merchant's checkout sessions for the public page (AG-028). Never writes, never locks. */
@Service
public class CheckoutPreviewService {
    private final CheckoutSessionRepository sessions;
    private final ObjectMapper json;
    private final String merchant;

    public CheckoutPreviewService(CheckoutSessionRepository sessions, ObjectMapper json,
                                  @Value("${agent.merchant-id:acp-platform}") String merchant) {
        this.sessions = sessions;
        this.json = json;
        this.merchant = merchant.trim();
    }

    @Transactional(readOnly = true)
    public CheckoutPreview preview(String id) {
        CheckoutSession session = sessions.findByMerchantIdAndPublicId(merchant, id).orElseThrow(() ->
                new AgentProtocolException(404,
                        AgentErrorResponse.invalid("SESSION_NOT_FOUND", "结算会话不存在", "checkout_session_id")));
        return new CheckoutPreview(session.getPublicId(), session.getStatus().name().toLowerCase(Locale.ROOT),
                session.getCurrency(), lines(session),
                List.of(new CheckoutPreview.Total("subtotal", session.getTotalCents())));
    }

    /** Copies the five public fields of each stored line; anything else stored with a line stays private. */
    private List<CheckoutPreview.Line> lines(CheckoutSession session) {
        try {
            List<CheckoutPreview.Line> result = new ArrayList<>();
            for (JsonNode row : json.readTree(session.getLinesJson())) {
                result.add(new CheckoutPreview.Line(row.path("id").asText(), row.path("name").asText(),
                        row.path("quantity").bigIntegerValue(), row.path("unit_price").bigIntegerValue(),
                        row.path("line_total").bigIntegerValue()));
            }
            return result;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("结算会话明细无法读取", ex);
        }
    }
}
