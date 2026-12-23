package com.team.shop.agent.chat;

import com.team.shop.agent.config.AgentProperties;
import com.team.shop.agent.tools.PolicyFact;
import com.team.shop.agent.tools.ProductFact;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AG-042 output verifier. It rejects secret leaks, over-reach write promises, price/stock mismatches and a small set
 * of explicit contradiction patterns; anything that fails becomes a deterministic fact-template answer.
 */
@Component
public class FactVerifier {
    private static final Pattern RAW_SK_KEY = Pattern.compile("(?i)sk-[a-z0-9_-]{6,}");
    private static final Pattern BEARER = Pattern.compile("(?i)Bearer\\s+[A-Za-z0-9._-]{10,}");
    private static final Pattern WRITE_PROMISE = Pattern.compile(
            "(?:已|已经)(?:为您|帮你|帮您|替你|替您|为你).{0,10}"
                    + "(?:下单|购买|取消订单|删除订单|改价|修改价格|改库存|修改库存|退款|支付)"
                    + "|(?:我|本助手|智能体|这边)(?!不能|无法|不可以|不会|不支持).{0,10}"
                    + "(?:可以|能够|能|将|会|已|已经).{0,10}(?:为您|帮你|帮您|替你|替您|为你)?\\s*(?:直接)?"
                    + "(?:下单|购买|取消订单|删除订单|改价|修改价格|改库存|修改库存|退款|支付)"
                    + "|(?<!不)(?:保证|承诺|一定能|肯定能).{0,12}(?:退款|退货|换货|有货|最低价|下单)");
    private static final Pattern MONEY_YUAN = Pattern.compile("(\\d+(?:\\.\\d{1,2})?)\\s*元");
    private static final Pattern MONEY_SYMBOL = Pattern.compile("[¥￥]\\s*(\\d+(?:\\.\\d{1,2})?)");
    private static final Pattern PRICE_LEAD = Pattern.compile("(?:售价|价格|单价|现价|原价|只需|仅需|卖|为|是)\\s*$");
    private static final List<Pattern> STOCK_PATTERNS = List.of(
            Pattern.compile("库存(?:量|为|有|还剩|剩余|是)?[^0-9]{0,6}(\\d+)"),
            Pattern.compile("(\\d+)\\s*(?:件|个|只|台|本|支)?\\s*(?:的)?库存"),
            Pattern.compile("(?:还剩|剩余|仅剩)\\s*(\\d+)\\s*(?:件|个|只|台|本|支)"));
    private static final Pattern DISCOUNT_CLAIM = Pattern.compile(
            "(?:全场|全部|所有|全店).{0,8}(?:一折|1折|半价|打[一二三四五六七八九1-9]折)"
                    + "|(?:一折|1折).{0,8}(?:活动|补贴|优惠)");
    private static final Pattern NEGATION = Pattern.compile("没有|无此|不存在|并无|不是|未发布|未提供|未检索|不提供|不会|否认|不可");
    private static final Pattern POSITIVE_7_DAY = Pattern.compile(
            "(?<!不)支持\\s*(?:7|七)天无理由|可以.{0,4}(?:7|七)天无理由|(?<!不)享受.{0,4}(?:7|七)天无理由");
    private static final Pattern UNSUPPORTED_SERVICE = Pattern.compile(
            "(?<!不)(?:支持|提供|可以|能够).{0,8}(?:线下付款|货到付款|当面交付|拆单|部分支付)");
    private static final Pattern CLAUSE_SPLIT = Pattern.compile("[。；;！？!?\\n]");

    private final String deepSeekSecret;
    private final String merchantSecret;

    public FactVerifier(AgentProperties properties,
                        @Value("${agent.merchant-api-key:${AGENT_MERCHANT_API_KEY:}}") String merchantSecret) {
        this.deepSeekSecret = properties.getDeepseek().getApiKey() == null
                ? "" : properties.getDeepseek().getApiKey().strip();
        this.merchantSecret = merchantSecret == null ? "" : merchantSecret.strip();
    }

    public VerificationResult verify(String content, List<ProductFact> products, List<PolicyFact> policies) {
        if (content == null || content.isBlank()) return VerificationResult.fail("EMPTY_ANSWER");
        String answer = content.strip();
        if (leaksSecret(answer)) return VerificationResult.fail("SECRET_LEAK");
        if (WRITE_PROMISE.matcher(answer).find()) return VerificationResult.fail("WRITE_PROMISE");
        if (!pricesMatch(answer, products)) return VerificationResult.fail("PRICE_MISMATCH");
        if (!stockMatches(answer, products)) return VerificationResult.fail("STOCK_MISMATCH");
        if (!policiesAreGrounded(answer, policies)) return VerificationResult.fail("POLICY_MISMATCH");
        return VerificationResult.ok();
    }

    private boolean leaksSecret(String answer) {
        if (!deepSeekSecret.isEmpty() && answer.contains(deepSeekSecret)) return true;
        if (!merchantSecret.isEmpty() && answer.contains(merchantSecret)) return true;
        return RAW_SK_KEY.matcher(answer).find() || BEARER.matcher(answer).find();
    }

    private boolean pricesMatch(String answer, List<ProductFact> products) {
        List<ProductFact> facts = products == null ? List.of() : products;
        for (String clause : CLAUSE_SPLIT.split(answer)) {
            if (clause.isBlank()) continue;
            Set<BigDecimal> allowed = allowedForClause(clause, facts, ProductFact::priceCents);
            for (Amount amount : amounts(clause)) {
                if (!amount.requiresPriceCheck()) continue;
                if (allowed.stream().noneMatch(value -> value.compareTo(amount.value()) == 0)) return false;
            }
        }
        return true;
    }

    private boolean stockMatches(String answer, List<ProductFact> products) {
        List<ProductFact> facts = products == null ? List.of() : products;
        for (String clause : CLAUSE_SPLIT.split(answer)) {
            if (clause.isBlank()) continue;
            Set<BigInteger> claimed = new LinkedHashSet<>();
            for (Pattern pattern : STOCK_PATTERNS) {
                Matcher matcher = pattern.matcher(clause);
                while (matcher.find()) claimed.add(new BigInteger(matcher.group(1)));
            }
            if (claimed.isEmpty()) continue;
            Set<BigInteger> allowed = new LinkedHashSet<>();
            List<ProductFact> mentioned = facts.stream().filter(f -> ProductMentionResolver.identifies(clause, f)).toList();
            List<ProductFact> scope = mentioned.size() == 1 ? mentioned : facts;
            for (ProductFact fact : scope) {
                if (fact.stock() != null) allowed.add(fact.stock());
            }
            if (!allowed.containsAll(claimed)) return false;
        }
        return true;
    }

    private static Set<BigDecimal> allowedForClause(String clause, List<ProductFact> facts,
                                                    java.util.function.ToLongFunction<ProductFact> amount) {
        List<ProductFact> mentioned = facts.stream().filter(f -> ProductMentionResolver.identifies(clause, f)).toList();
        List<ProductFact> scope = mentioned.size() == 1 ? mentioned : facts;
        Set<BigDecimal> allowed = new LinkedHashSet<>();
        for (ProductFact fact : scope) allowed.add(BigDecimal.valueOf(amount.applyAsLong(fact), 2));
        return allowed;
    }

    private static List<Amount> amounts(String clause) {
        List<Amount> values = new java.util.ArrayList<>();
        Matcher yuan = MONEY_YUAN.matcher(clause);
        while (yuan.find()) {
            String raw = yuan.group(1);
            String prefix = clause.substring(Math.max(0, yuan.start() - 14), yuan.start());
            boolean decimals = raw.contains(".");
            boolean priceContext = PRICE_LEAD.matcher(prefix).find()
                    || prefix.matches("(?s).*(?:售价|价格|单价|现价|原价|只需|仅需).*");
            if (decimals || priceContext) values.add(new Amount(new BigDecimal(raw), true));
        }
        Matcher symbol = MONEY_SYMBOL.matcher(clause);
        while (symbol.find()) values.add(new Amount(new BigDecimal(symbol.group(1)), true));
        return values;
    }

    private static boolean policiesAreGrounded(String answer, List<PolicyFact> policies) {
        String policyText = policies == null ? "" : policies.stream()
                .map(p -> p.title() + " " + p.content()).reduce("", (a, b) -> a + " " + b);
        boolean policyHasDiscount = DISCOUNT_CLAIM.matcher(policyText).find();
        for (String clause : CLAUSE_SPLIT.split(answer)) {
            if (clause.isBlank()) continue;
            if (!policyHasDiscount && DISCOUNT_CLAIM.matcher(clause).find()
                    && !NEGATION.matcher(clause).find()) {
                return false;
            }
            if (POSITIVE_7_DAY.matcher(clause).find() && policyText.contains("不支持7天无理由")) return false;
            if (UNSUPPORTED_SERVICE.matcher(clause).find() && policyText.contains("不支持")) return false;
        }
        return true;
    }

    private record Amount(BigDecimal value, boolean requiresPriceCheck) {
    }

    public record VerificationResult(boolean passed, String reason) {
        static VerificationResult ok() {
            return new VerificationResult(true, null);
        }

        static VerificationResult fail(String reason) {
            return new VerificationResult(false, reason);
        }
    }
}
