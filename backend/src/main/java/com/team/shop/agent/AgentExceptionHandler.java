package com.team.shop.agent;

import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@Order(0)
public class AgentExceptionHandler {
    @ExceptionHandler(AgentProtocolException.class)
    public ResponseEntity<AgentErrorResponse> handle(AgentProtocolException e) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(e.getStatus());
        // A repeated complete (new key on an already-ordered session) is answered as a replay of the original order.
        if ("ORDER_ALREADY_EXISTS".equals(e.getError().code())) {
            builder.header("Idempotent-Replayed", "true");
        }
        return builder.body(e.getError());
    }
}
