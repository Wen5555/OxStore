package com.team.shop.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.team.shop.entity.IdempotencyRecord;
import com.team.shop.repository.IdempotencyRecordRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.ContentCachingResponseWrapper;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicReference;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequestWrapper;

/** Stores and replays successful Agent POST responses in the AG-015 table. */
@Component
public class AgentIdempotencyFilter extends OncePerRequestFilter {
    private final IdempotencyRecordRepository records;
    private final TransactionTemplate transaction;
    private final ObjectMapper mapper;

    public AgentIdempotencyFilter(IdempotencyRecordRepository records,
                                  org.springframework.transaction.PlatformTransactionManager transactionManager,
                                  ObjectMapper mapper) {
        this.records = records;
        this.transaction = new TransactionTemplate(transactionManager);
        this.mapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !Boolean.TRUE.equals(request.getAttribute(AgentProtocol.AGENT_REQUEST_ATTRIBUTE))
                || !"POST".equalsIgnoreCase(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest rawRequest, HttpServletResponse rawResponse, FilterChain chain)
            throws ServletException, IOException {
        byte[] requestBody = rawRequest.getInputStream().readAllBytes();
        HttpServletRequest request = new CachedBodyRequest(rawRequest, requestBody);
        ContentCachingResponseWrapper response = rawResponse instanceof ContentCachingResponseWrapper r
                ? r : new ContentCachingResponseWrapper(rawResponse);
        String merchant = (String) request.getAttribute(AgentProtocol.MERCHANT_ATTRIBUTE);
        String key = (String) request.getAttribute(AgentProtocol.IDEMPOTENCY_KEY_ATTRIBUTE);
        String method = request.getMethod().toUpperCase();
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String digest = digest(requestBody);
        AtomicReference<Exception> checked = new AtomicReference<>();
        transaction.executeWithoutResult(status -> {
            try {
                var prior = records.findScopeForUpdate(merchant, method, path, key);
                if (prior.isPresent()) {
                    IdempotencyRecord record = prior.get();
                    if (record.isReplayOf(digest)) {
                        replay(response, record);
                    } else {
                        conflict(response, path, record);
                    }
                    return;
                }
                chain.doFilter(request, response);
                if (response.getStatus() >= 200 && response.getStatus() < 300) {
                    String body = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
                    if (body.isBlank()) body = "{}";
                    var session = request.getAttribute(AgentProtocol.CHECKOUT_SESSION_ATTRIBUTE);
                    records.saveAndFlush(IdempotencyRecord.store(merchant, method, path, key, digest,
                            response.getStatus(), body, session instanceof com.team.shop.entity.CheckoutSession s ? s : null));
                }
            } catch (IOException | ServletException ex) {
                checked.set(ex);
                status.setRollbackOnly();
            }
        });
        if (checked.get() instanceof IOException ex) throw ex;
        if (checked.get() instanceof ServletException ex) throw ex;
        response.copyBodyToResponse();
    }

    private void replay(ContentCachingResponseWrapper response, IdempotencyRecord record) throws IOException {
        response.resetBuffer();
        response.setStatus(record.getResponseStatus());
        response.setHeader("Idempotent-Replayed", "true");
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json");
        response.getWriter().write(record.getResponseBody());
    }

    private void conflict(ContentCachingResponseWrapper response, String path, IdempotencyRecord record) throws IOException {
        try {
            JsonNode original = mapper.readTree(record.getResponseBody());
            ObjectNode body = mapper.createObjectNode();
            body.put("type", "request_not_idempotent");
            body.put("code", "ORDER_ALREADY_EXISTS");
            body.put("message", "同一幂等键已经成功创建订单");
            body.put("param", "$.headers.Idempotency-Key");
            if (path.endsWith("/complete") && original != null && original.has("order")) body.set("order", original.get("order"));
            AgentErrorWriter.write(response, path.endsWith("/complete") && original != null && original.has("order") ? 409 : 400,
                    mapper.treeToValue(body, AgentErrorResponse.class));
            response.setHeader("Idempotent-Replayed", "true");
        } catch (Exception ex) {
            AgentErrorWriter.write(response, 400,
                    AgentErrorResponse.invalid("INVALID_PARAMS", "幂等键已用于不同请求", "$.headers.Idempotency-Key"));
        }
    }

    private String digest(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body == null ? new byte[0] : body));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private static final class CachedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;

        private CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body == null ? new byte[0] : body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream input = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public int read() { return input.read(); }
                @Override public boolean isFinished() { return input.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) { }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
