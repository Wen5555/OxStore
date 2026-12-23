package com.team.shop.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.team.shop.entity.CheckoutSession;
import com.team.shop.entity.IdempotencyRecord;
import com.team.shop.repository.IdempotencyRecordRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Stores and replays successful Agent POST responses in the AG-015 table (AG-004).
 *
 * <ul>
 *   <li>The whole request runs in one transaction with the receipt, so a 2xx and its receipt commit together and
 *       anything else (a non-2xx answer or an exception) rolls the business writes back and stores nothing.</li>
 *   <li>Same scope (merchant, method, path, key) and same request digest: the first response is replayed with
 *       {@code Idempotent-Replayed: true}. Same scope, different digest: 400 {@code INVALID_PARAMS}; for a repeated
 *       {@code complete} that already made an order: 409 {@code ORDER_ALREADY_EXISTS} with the original order.</li>
 *   <li>Two identical first requests at once: the one that loses the unique key rolls back its own writes and is
 *       answered from the winner's receipt. The same holds when the later one was held on a row lock instead and then
 *       found the work already done (a completed session, a cancelled cart): the receipt answers, not that refusal.</li>
 * </ul>
 */
@Component
public class AgentIdempotencyFilter extends OncePerRequestFilter {
    private static final int MAX_PATH = 255;
    /** Chat writes no business data and waits seconds for a model, so it must not run inside the receipt transaction. */
    private static final String CHAT_PATH = "/api/agent/chat";
    private final ConcurrentHashMap<String, CompletableFuture<Void>> chatsInFlight = new ConcurrentHashMap<>();

    private final IdempotencyRecordRepository records;
    private final TransactionTemplate transaction;
    private final ObjectMapper mapper;

    public AgentIdempotencyFilter(IdempotencyRecordRepository records, PlatformTransactionManager transactionManager,
                                  ObjectMapper mapper) {
        this.records = records;
        this.transaction = new TransactionTemplate(transactionManager);
        // A missing receipt must not acquire an InnoDB REPEATABLE READ gap lock: concurrent first requests
        // would then deadlock when inserting their receipts. Existing receipts still use FOR UPDATE; the
        // unique scope constraint makes the losing insert roll back and replay the committed winner.
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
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
        String path = normalizedPath(request);
        if (path.length() > MAX_PATH) {
            AgentErrorWriter.write(response, 400,
                    AgentErrorResponse.invalid("INVALID_PARAMS", "资源路径过长", "$.path"));
            response.copyBodyToResponse();
            return;
        }
        Scope scope = new Scope((String) request.getAttribute(AgentProtocol.MERCHANT_ATTRIBUTE),
                request.getMethod().toUpperCase(), path, (String) request.getAttribute(AgentProtocol.IDEMPOTENCY_KEY_ATTRIBUTE),
                digest(requestBody));
        if (CHAT_PATH.equals(path)) {
            runChat(scope, request, response, chain);
            response.copyBodyToResponse();
            return;
        }
        try {
            if (runInTransaction(scope, request, response, chain)) {
                // Refused after running. A request with the same key may have committed while this one waited.
                answerFromCommittedReceipt(scope, response);
            }
        } catch (DataIntegrityViolationException race) {
            // Lost the unique key to an identical request running at the same time. Our own transaction is already
            // rolled back; answer from the winner's committed receipt instead of reporting a server error.
            if (!answerFromCommittedReceipt(scope, response)) throw race;
        }
        response.copyBodyToResponse();
    }

    /**
     * Chat: no surrounding transaction, so a slow model never holds a database connection (the tools and the audit row
     * use their own short transactions). Requests with the same key wait for the first one in this instance and then
     * replay its receipt, so the model is called once. Only the receipt itself is written here, after a 2xx answer.
     */
    private void runChat(Scope scope, HttpServletRequest request, ContentCachingResponseWrapper response,
                         FilterChain chain) throws ServletException, IOException {
        String flight = scope.merchant() + "\n" + scope.key();
        CompletableFuture<Void> mine = new CompletableFuture<>();
        for (CompletableFuture<Void> other; (other = chatsInFlight.putIfAbsent(flight, mine)) != null; ) {
            other.join();
        }
        try {
            if (answerFromCommittedReceipt(scope, response)) return;
            chain.doFilter(request, response);
            int code = response.getStatus();
            if (code < 200 || code >= 300) return;
            String body = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
            try {
                transaction.executeWithoutResult(status -> records.saveAndFlush(IdempotencyRecord.store(
                        scope.merchant(), scope.method(), scope.path(), scope.key(), scope.digest(), code, body, null)));
            } catch (DataIntegrityViolationException race) {
                // Another instance stored this key first: its answer is the one every retry must see.
                if (!answerFromCommittedReceipt(scope, response)) throw race;
            }
        } finally {
            chatsInFlight.remove(flight, mine);
            mine.complete(null);
        }
    }

    /** Replaces the response with the answer a stored receipt gives, if there is one; leaves it alone otherwise. */
    private boolean answerFromCommittedReceipt(Scope scope, ContentCachingResponseWrapper response) {
        return Boolean.TRUE.equals(transaction.execute(status -> {
            if (records.findScopeForUpdate(scope.merchant(), scope.method(), scope.path(), scope.key()).isEmpty()) {
                return false;
            }
            response.reset();
            try {
                return answerFromReceipt(scope, response);
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
        }));
    }

    /** True when the request ran and was refused (not a 2xx), so its writes were rolled back. */
    private boolean runInTransaction(Scope scope, HttpServletRequest request, ContentCachingResponseWrapper response,
                                  FilterChain chain) throws ServletException, IOException {
        AtomicReference<Exception> checked = new AtomicReference<>();
        AtomicBoolean refused = new AtomicBoolean();
        transaction.executeWithoutResult(status -> {
            try {
                if (answerFromReceipt(scope, response)) return;
                chain.doFilter(request, response);
                int code = response.getStatus();
                if (code >= 200 && code < 300) {
                    String body = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
                    if (body.isBlank()) body = "{}";
                    Object session = request.getAttribute(AgentProtocol.CHECKOUT_SESSION_ATTRIBUTE);
                    records.saveAndFlush(IdempotencyRecord.store(scope.merchant(), scope.method(), scope.path(), scope.key(),
                            scope.digest(), code, body, session instanceof CheckoutSession s ? s : null));
                } else {
                    // A handled business error (409 STOCK_NOT_ENOUGH ...) must undo what the request wrote. Setting
                    // it here also keeps a rollback-only mark from an inner @Transactional from surfacing as a 500.
                    status.setRollbackOnly();
                    refused.set(true);
                }
            } catch (IOException | ServletException ex) {
                checked.set(ex);
                status.setRollbackOnly();
            }
        });
        if (checked.get() instanceof IOException ex) throw ex;
        if (checked.get() instanceof ServletException ex) throw ex;
        return refused.get();
    }

    /** Replay or conflict when a receipt exists for the scope; false when this is a first request. */
    private boolean answerFromReceipt(Scope scope, ContentCachingResponseWrapper response) throws IOException {
        var prior = records.findScopeForUpdate(scope.merchant(), scope.method(), scope.path(), scope.key());
        if (prior.isEmpty()) return false;
        IdempotencyRecord record = prior.get();
        if (record.isReplayOf(scope.digest())) {
            replay(response, record);
        } else {
            conflict(response, scope.path(), record);
        }
        return true;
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
        JsonNode original = readOrNull(record.getResponseBody());
        if (path.endsWith("/complete") && original != null && original.has("order")) {
            AgentErrorWriter.write(response, 409, AgentErrorResponse.orderAlreadyExists(original.get("order")));
            response.setHeader("Idempotent-Replayed", "true");
        } else {
            AgentErrorWriter.write(response, 400, AgentErrorResponse.invalid("INVALID_PARAMS",
                    "该幂等键已用于不同的请求，请换一个新的 Idempotency-Key。", "$.headers.Idempotency-Key"));
        }
    }

    private JsonNode readOrNull(String json) {
        try {
            return mapper.readTree(json);
        } catch (IOException ex) {
            return null;
        }
    }

    /** The resource path as the scope key: no context path, no ;params, no trailing slash. */
    static String normalizedPath(HttpServletRequest request) {
        String uri = request.getRequestURI().substring(request.getContextPath().length());
        int semicolon = uri.indexOf(';');
        if (semicolon >= 0) uri = uri.substring(0, semicolon);
        while (uri.length() > 1 && uri.endsWith("/")) uri = uri.substring(0, uri.length() - 1);
        return uri;
    }

    /** SHA-256 of the canonical JSON (keys sorted, no insignificant whitespace); raw bytes when the body is not JSON. */
    private String digest(byte[] body) {
        byte[] canonical = body == null ? new byte[0] : body;
        if (canonical.length > 0) {
            try {
                JsonNode tree = mapper.readTree(canonical);
                if (tree != null && !tree.isMissingNode()) canonical = mapper.writeValueAsBytes(sortKeys(tree));
            } catch (IOException ignored) {
                // not JSON: the raw bytes are the digest input
            }
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private JsonNode sortKeys(JsonNode node) {
        if (node.isObject()) {
            List<String> names = new ArrayList<>();
            for (Iterator<String> it = node.fieldNames(); it.hasNext(); ) names.add(it.next());
            Collections.sort(names);
            ObjectNode sorted = mapper.createObjectNode();
            for (String name : names) sorted.set(name, sortKeys(node.get(name)));
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode array = mapper.createArrayNode();
            for (JsonNode element : node) array.add(sortKeys(element));
            return array;
        }
        return node;
    }

    private record Scope(String merchant, String method, String path, String key, String digest) { }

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
