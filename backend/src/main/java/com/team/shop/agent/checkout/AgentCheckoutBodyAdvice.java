package com.team.shop.agent.checkout;

import com.team.shop.agent.AgentErrorResponse;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = AgentCheckoutController.class)
@Order(-1)
public class AgentCheckoutBodyAdvice {
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<AgentErrorResponse> malformed() {
        return ResponseEntity.badRequest().body(AgentErrorResponse.invalid("INVALID_PARAMS", "请求体须为合法 JSON", "$"));
    }
}
