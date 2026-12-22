package com.team.shop.agent;

import com.team.shop.dto.ApiResponse;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * DEF-AG-002: errors raised outside the Agent controllers (unknown sub-path, wrong method, unhandled failure) are
 * produced by the Web exception handler. On Agent paths they are rewritten to the four-field ACP body; the HTTP
 * status is left as it was.
 */
@RestControllerAdvice
public class AgentErrorEnvelopeAdvice implements ResponseBodyAdvice<Object> {
    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        if (!(body instanceof ApiResponse<?> web)
                || !(request instanceof ServletServerHttpRequest servletRequest)
                || !(response instanceof ServletServerHttpResponse servletResponse)) {
            return body;
        }
        var raw = servletRequest.getServletRequest();
        int status = servletResponse.getServletResponse().getStatus();
        if (status < 400 || !AgentProtocol.isAgentPath(raw.getRequestURI().substring(raw.getContextPath().length()))) {
            return body;
        }
        if (status >= 500) {
            return new AgentErrorResponse("processing_error", "INTERNAL_ERROR", "服务器内部错误", "$", null);
        }
        return switch (status) {
            case 404 -> AgentErrorResponse.invalid("NOT_FOUND", web.getMessage(), "$.path");
            case 405 -> AgentErrorResponse.invalid("METHOD_NOT_ALLOWED", web.getMessage(), "$.method");
            default -> AgentErrorResponse.invalid("INVALID_PARAMS", web.getMessage(), "$");
        };
    }
}
