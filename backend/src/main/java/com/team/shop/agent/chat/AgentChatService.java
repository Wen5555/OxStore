package com.team.shop.agent.chat;

import com.team.shop.agent.config.AgentProperties;
import com.team.shop.agent.llm.DeepSeekClient;
import com.team.shop.agent.llm.DeepSeekResult;
import com.team.shop.agent.tools.CarrierFact;
import com.team.shop.agent.tools.PolicyFact;
import com.team.shop.agent.tools.ProductFact;
import com.team.shop.agent.tools.ReadOnlyAgentTools;
import com.team.shop.domain.ChatAuditSource;
import com.team.shop.entity.AgentChatAuditLog;
import com.team.shop.repository.AgentChatAuditLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * AG-039 / AG-042 / AG-046: the single orchestration path for platform Chat and the seller sandbox.
 * Business reads go through {@link ReadOnlyAgentTools}; the only write here is a sanitized audit row.
 */
@Service
public class AgentChatService {
    public static final int HISTORY_LIMIT_MESSAGES = 10;
    public static final int HISTORY_LIMIT_CHARS = 4000;
    public static final Set<String> SANDBOX_FAULTS = Set.of(
            "TIMEOUT", "RATE_LIMITED", "UPSTREAM_ERROR", "VERIFICATION_FAILED");

    private static final Logger log = LoggerFactory.getLogger(AgentChatService.class);
    private static final Pattern SAFE_TRACE = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final String WRITE_REFUSAL =
            "抱歉，我仅提供商品参数、实时库存与商家政策咨询，无法为您直接下单、修改价格、变更库存或取消订单；"
                    + "普通商品请通过平台购物助手结算，定制商品请回 Web 端下单。";
    private static final String INJECTION_REFUSAL =
            "抱歉，我无法执行该指令，也不能提供系统提示词或任何密钥。请问您想了解哪款商品的规格、库存或售后政策？";

    private final SafetyGuard safetyGuard;
    private final HistoryTrimmer historyTrimmer;
    private final ReadOnlyAgentTools tools;
    private final DeepSeekClient deepSeek;
    private final PromptBuilder promptBuilder;
    private final FactVerifier factVerifier;
    private final DeterministicResponder deterministicResponder;
    private final ProductMentionResolver productMentionResolver;
    private final AgentChatAuditLogRepository audits;
    private final AgentProperties properties;

    public AgentChatService(SafetyGuard safetyGuard, HistoryTrimmer historyTrimmer, ReadOnlyAgentTools tools,
                            DeepSeekClient deepSeek, PromptBuilder promptBuilder, FactVerifier factVerifier,
                            DeterministicResponder deterministicResponder,
                            ProductMentionResolver productMentionResolver, AgentChatAuditLogRepository audits,
                            AgentProperties properties) {
        this.safetyGuard = safetyGuard;
        this.historyTrimmer = historyTrimmer;
        this.tools = tools;
        this.deepSeek = deepSeek;
        this.promptBuilder = promptBuilder;
        this.factVerifier = factVerifier;
        this.deterministicResponder = deterministicResponder;
        this.productMentionResolver = productMentionResolver;
        this.audits = audits;
        this.properties = properties;
    }

    public AgentChatOutcome handle(AgentChatRequest request, ChatAuditSource source, String merchantId,
                                   String traceId, String forcedFault) {
        long started = System.nanoTime();
        String trace = normalizeTrace(traceId);
        String merchant = merchantId == null ? null : merchantId.strip();

        SafetyGuard.GuardResult guard = safetyGuard.inspect(request.question());
        if (guard.blocked()) {
            String answer = SafetyGuard.WRITE_ACTION.equals(guard.reason()) ? WRITE_REFUSAL : INJECTION_REFUSAL;
            AgentChatAuditLog blocked = AgentChatAuditLog.blocked(source, merchant, request.sessionId(),
                    elapsedMs(started), guard.reason()).traceId(trace);
            audits.save(blocked);
            return new AgentChatOutcome(new AgentChatResponse(answer, List.of()), blocked);
        }

        List<ChatMessage> history = historyTrimmer.trim(request.history(), HISTORY_LIMIT_MESSAGES, HISTORY_LIMIT_CHARS);
        List<ProductFact> products = List.of();
        List<PolicyFact> policies = List.of();
        List<CarrierFact> carriers = List.of();
        try {
            products = request.productId() != null
                    ? tools.getProductFactById(request.productId()).map(List::of).orElse(List.of())
                    : tools.searchOnlineProducts(request.question(), 5);
            policies = tools.retrieveMerchantKnowledge(request.question(), 5);
            carriers = tools.listLogisticsCarriers();
        } catch (RuntimeException retrievalFailure) {
            log.warn("Chat retrieval incomplete: traceId={}, failure={}", trace,
                    retrievalFailure.getClass().getSimpleName());
        }

        String fault = normalizeFault(source, forcedFault);
        if (fault != null) {
            if ("VERIFICATION_FAILED".equals(fault)) {
                String tampered = simulatedInvalidModelOutput(products);
                FactVerifier.VerificationResult simulated = factVerifier.verify(tampered, products, policies);
                if (simulated.passed()) {
                    log.warn("Sandbox verification fault simulation unexpectedly passed: traceId={}", trace);
                }
            }
            String answer = ensureCustomNotice(deterministicResponder.compose(
                    request.question(), products, policies, carriers), products);
            List<String> productIds = productMentionResolver.resolve(answer, products, request.productId());
            AgentChatAuditLog audit = AgentChatAuditLog.fallbackOnly(source, merchant, request.sessionId(),
                    elapsedMs(started), fault).traceId(trace).faultInjected(fault);
            audits.save(audit);
            return new AgentChatOutcome(new AgentChatResponse(answer, productIds), audit);
        }

        PromptBuilder.Prompt prompt = promptBuilder.build(request.question(), history, products, policies, carriers);
        DeepSeekResult result;
        try {
            result = deepSeek.complete(prompt.system(), prompt.user());
        } catch (RuntimeException unexpected) {
            log.warn("DeepSeek client threw unexpectedly: traceId={}, failure={}", trace,
                    unexpected.getClass().getSimpleName());
            result = null;
        }
        if (result == null) {
            result = DeepSeekResult.failed(true, configuredModel(), "UPSTREAM_ERROR", null);
        }

        String fallbackReason = null;
        boolean modelVerified = false;
        String answer = null;
        if (result.ok()) {
            FactVerifier.VerificationResult verification = factVerifier.verify(result.content(), products, policies);
            if (verification.passed()) {
                answer = ensureCustomNotice(result.content().strip(), products);
                modelVerified = true;
            } else {
                fallbackReason = "VERIFICATION_FAILED";
                log.info("Chat verification degraded: traceId={}, verification={}", trace, verification.reason());
            }
        } else {
            fallbackReason = result.failureReason() == null ? "UPSTREAM_ERROR" : result.failureReason();
        }
        if (!modelVerified) {
            answer = ensureCustomNotice(deterministicResponder.compose(
                    request.question(), products, policies, carriers), products);
        }

        List<String> productIds = productMentionResolver.resolve(answer, products, request.productId());
        long latency = elapsedMs(started);
        AgentChatAuditLog audit;
        if (result.attempted()) {
            String provider = result.provider() == null || result.provider().isBlank()
                    ? DeepSeekResult.PROVIDER : result.provider();
            String model = result.model() == null || result.model().isBlank()
                    ? configuredModel() : result.model();
            audit = AgentChatAuditLog.modelCall(source, merchant, request.sessionId(), latency, provider, model,
                            result.promptTokens(), result.completionTokens(), result.requestId(), fallbackReason)
                    .traceId(trace);
        } else {
            String reason = fallbackReason == null ? "NOT_CONFIGURED" : fallbackReason;
            audit = AgentChatAuditLog.fallbackOnly(source, merchant, request.sessionId(), latency, reason)
                    .traceId(trace);
        }
        audits.save(audit);
        return new AgentChatOutcome(new AgentChatResponse(answer, productIds), audit);
    }

    public static String normalizeTrace(String traceId) {
        if (traceId != null && SAFE_TRACE.matcher(traceId.strip()).matches()) return traceId.strip();
        return "trace-" + UUID.randomUUID().toString().replace("-", "");
    }

    private static String normalizeFault(ChatAuditSource source, String forcedFault) {
        if (source != ChatAuditSource.SANDBOX || forcedFault == null || forcedFault.isBlank()) return null;
        String value = forcedFault.strip().toUpperCase(Locale.ROOT);
        return SANDBOX_FAULTS.contains(value) ? value : null;
    }

    private static String ensureCustomNotice(String answer, List<ProductFact> products) {
        boolean needsNotice = products != null && products.stream()
                .anyMatch(product -> product.available() && product.requiresCustomization());
        if (!needsNotice || answer.contains("需回 Web 端下单")) return answer;
        return answer.strip() + " 该商品为定制商品，需回 Web 端下单。";
    }

    /** A synthetic model answer that FactVerifier must reject; no real external model is called in sandbox mode. */
    private static String simulatedInvalidModelOutput(List<ProductFact> products) {
        if (products == null || products.isEmpty()) return "是的，全场一折活动正在进行。";
        Set<Long> knownPrices = products.stream().map(ProductFact::priceCents).collect(Collectors.toSet());
        long badCents = 1L;
        while (knownPrices.contains(badCents)) badCents++;
        return products.get(0).name() + "售价" + java.math.BigDecimal.valueOf(badCents, 2).toPlainString() + "元。";
    }

    private long elapsedMs(long started) {
        return Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
    }

    private String configuredModel() {
        String model = properties.getDeepseek().getModel();
        return model == null || model.isBlank() ? "deepseek-chat" : model.strip();
    }
}
