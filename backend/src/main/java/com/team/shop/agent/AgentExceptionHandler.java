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
        return ResponseEntity.status(e.getStatus()).body(e.getError());
    }
}
