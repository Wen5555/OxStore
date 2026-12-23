package com.team.shop.agent.chat;

import com.team.shop.agent.config.AgentProperties;
import com.team.shop.agent.tools.PolicyFact;
import com.team.shop.agent.tools.ProductFact;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AG-042 output verifier. It rejects secret leaks, over-reach write promises, price/stock mismatches, swapped
 * multi-product "分别" claims and policy numeric/procedural contradictions. Any failure becomes a deterministic
 * fact-template answer in {@link AgentChatService}.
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
            Pattern.compile("(?:还剩|剩余|仅剩|只剩)\\s*(\\d+)\\s*(?:件|个|只|台|本|支)"));
    private static final Pattern DISCOUNT_CLAIM = Pattern.compile(
            "(?:全场|全部|所有|全店).{0,8}(?:一折|1折|半价|打[一二三四五六七八九1-9]折)"
                    + "|(?:一折|1折).{0,8}(?:活动|补贴|优惠)");
    private static final Pattern NEGATION = Pattern.compile("没有|无此|不存在|并无|不是|并非|未发布|未提供|未检索|不提供|不会|否认|不可");
    private static final Pattern POSITIVE_7_DAY = Pattern.compile(
            "(?<!不)支持\\s*(?:7|七)天无理由|可以\\s*(?:7|七)天无理由|(?<!不)享受\\s*(?:7|七)天无理由");
    private static final Pattern UNSUPPORTED_SERVICE = Pattern.compile(
            "(?<!不)(?:支持|提供|可以|能够).{0,8}(?:线下付款|货到付款|当面交付|拆单|部分支付)");
    private static final Pattern CLAUSE_SPLIT = Pattern.compile("[。；;！？!?\\n]");
    private static final Pattern SEGMENT_SPLIT = Pattern.compile("[，,]");

    private static final Pattern POLICY_CN_LIMIT = Pattern.compile("(\\d+)\\s*个?\\s*中文字?符");
    private static final Pattern POLICY_EN_LIMIT = Pattern.compile("(\\d+)\\s*个?\\s*英文(?:字?符|字母)");
    private static final Pattern POLICY_WORKDAYS = Pattern.compile("(\\d+)\\s*个?\\s*工作日");
    private static final Pattern ANSWER_CHAR_LIMIT = Pattern.compile(
            "(\\d+)\\s*个?\\s*(中文字?符|中文|英文(?:字?符|字母)|英文|字)");
    private static final Pattern ANSWER_WORKDAYS = Pattern.compile("(\\d+)\\s*个?\\s*工作日");
    private static final Pattern ANSWER_WORKDAY_DAYS = Pattern.compile(
            "(?:工期|制作|增加|加)\\s*(?:为|到|至)?\\s*(\\d+)\\s*天");
    private static final Pattern SHIP_HOURS = Pattern.compile("(\\d+)\\s*小时(?:内)?[^0-9，。；;]{0,6}(?:发货|寄出)");
    private static final Pattern AUTO_CANCEL_HOURS = Pattern.compile("(\\d+)\\s*小时[^。；;]{0,24}自动取消");
    private static final Pattern MAX_TIMES = Pattern.compile("最多(?:只能)?(?:可以)?(?:申请)?\\s*(\\d+)\\s*次");
    private static final Pattern EARLY_AFTERSALE = Pattern.compile(
            "(?:支付后|付款后|下单后|收货后|购买后).{0,10}(?:即可|就可以|可以|就能|可).{0,8}(?:申请)?售后");
    private static final Pattern KEEP_WARM_HOURS = Pattern.compile("保温(?:时长|约|长达)?\\s*(\\d+)\\s*小时");
    private static final Pattern TEMPERATURE = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)\\s*(?:℃|°C|摄氏度)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DISHWASHER_POSITIVE = Pattern.compile("(?:可以|可).{0,8}洗碗机");
    private static final Pattern DISHWASHER_NEGATIVE = Pattern.compile("(?:不能|不可|不可以|不支持).{0,6}(?:放|用|放入)?洗碗机");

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
        if (!policiesAreGrounded(answer, policies, products)) return VerificationResult.fail("POLICY_MISMATCH");
        return VerificationResult.ok();
    }

    private boolean leaksSecret(String answer) {
        if (!deepSeekSecret.isEmpty() && answer.contains(deepSeekSecret)) return true;
        if (!merchantSecret.isEmpty() && answer.contains(merchantSecret)) return true;
        return RAW_SK_KEY.matcher(answer).find() || BEARER.matcher(answer).find();
    }

    private boolean pricesMatch(String answer, List<ProductFact> products) {
        List<ProductFact> facts = products == null ? List.of() : products;
        for (String sentence : CLAUSE_SPLIT.split(answer)) {
            if (sentence.isBlank()) continue;
            List<ProductFact> carried = List.of();
            for (String segment : SEGMENT_SPLIT.split(sentence)) {
                if (segment.isBlank()) continue;
                List<ProductFact> found = mentionedInOrder(segment, facts);
                if (!found.isEmpty()) carried = found;
                List<ProductFact> scope = !found.isEmpty() ? found : carried;
                List<Amount> checked = amounts(segment);
                if (checked.isEmpty()) continue;

                if (segment.contains("分别") && scope.size() > 1 && checked.size() == scope.size()) {
                    for (int i = 0; i < scope.size(); i++) {
                        BigDecimal expected = BigDecimal.valueOf(scope.get(i).priceCents(), 2);
                        if (expected.compareTo(checked.get(i).value()) != 0) return false;
                    }
                    continue;
                }

                Set<BigDecimal> allowed = new LinkedHashSet<>();
                for (ProductFact fact : (scope.isEmpty() ? facts : scope)) {
                    allowed.add(BigDecimal.valueOf(fact.priceCents(), 2));
                }
                for (Amount amount : checked) {
                    if (allowed.stream().noneMatch(value -> value.compareTo(amount.value()) == 0)) return false;
                }
            }
        }
        return true;
    }

    private boolean stockMatches(String answer, List<ProductFact> products) {
        List<ProductFact> facts = products == null ? List.of() : products;
        for (String sentence : CLAUSE_SPLIT.split(answer)) {
            if (sentence.isBlank()) continue;
            List<ProductFact> carried = List.of();
            for (String segment : SEGMENT_SPLIT.split(sentence)) {
                if (segment.isBlank()) continue;
                List<ProductFact> found = mentionedInOrder(segment, facts);
                if (!found.isEmpty()) carried = found;
                List<ProductFact> scope = !found.isEmpty() ? found : carried;
                boolean orderedStock = segment.contains("分别") && scope.size() > 1
                        && (segment.contains("库存") || segment.contains("现货")
                        || segment.contains("还剩") || segment.contains("剩余"));
                List<StockClaim> claims = orderedStock ? quantityClaims(segment) : stockClaims(segment);
                if (claims.isEmpty()) continue;

                if (segment.contains("分别") && scope.size() > 1 && claims.size() == scope.size()) {
                    for (int i = 0; i < scope.size(); i++) {
                        if (scope.get(i).stock() == null || !scope.get(i).stock().equals(claims.get(i).value())) {
                            return false;
                        }
                    }
                    continue;
                }

                Set<BigInteger> allowed = new LinkedHashSet<>();
                for (ProductFact fact : (scope.isEmpty() ? facts : scope)) {
                    if (fact.stock() != null) allowed.add(fact.stock());
                }
                for (StockClaim claim : claims) {
                    if (!allowed.contains(claim.value())) return false;
                }
            }
        }
        return true;
    }

    private static List<ProductFact> mentionedInOrder(String segment, List<ProductFact> facts) {
        List<PositionedProduct> positioned = new ArrayList<>();
        for (ProductFact fact : facts) {
            int index = ProductMentionResolver.firstMentionIndex(segment, fact);
            if (index >= 0) positioned.add(new PositionedProduct(fact, index));
        }
        return positioned.stream().sorted(Comparator.comparingInt(PositionedProduct::index))
                .map(PositionedProduct::fact).toList();
    }

    private static List<Amount> amounts(String clause) {
        List<Amount> values = new ArrayList<>();
        Matcher yuan = MONEY_YUAN.matcher(clause);
        while (yuan.find()) {
            String raw = yuan.group(1);
            String prefix = clause.substring(Math.max(0, yuan.start() - 14), yuan.start());
            boolean decimals = raw.contains(".");
            boolean priceContext = PRICE_LEAD.matcher(prefix).find()
                    || prefix.matches("(?s).*(?:售价|价格|单价|现价|原价|只需|仅需).*");
            if (decimals || priceContext) values.add(new Amount(new BigDecimal(raw), yuan.start(1)));
        }
        Matcher symbol = MONEY_SYMBOL.matcher(clause);
        while (symbol.find()) values.add(new Amount(new BigDecimal(symbol.group(1)), symbol.start(1)));
        values.sort(Comparator.comparingInt(Amount::start));
        return values;
    }

    private static List<StockClaim> stockClaims(String clause) {
        Map<Integer, StockClaim> byStart = new TreeMap<>();
        for (Pattern pattern : STOCK_PATTERNS) {
            Matcher matcher = pattern.matcher(clause);
            while (matcher.find()) {
                int start = matcher.start(1);
                byStart.putIfAbsent(start, new StockClaim(new BigInteger(matcher.group(1)), start));
            }
        }
        return byStart.values().stream().sorted(Comparator.comparingInt(StockClaim::start)).toList();
    }

    private static List<StockClaim> quantityClaims(String clause) {
        Pattern quantities = Pattern.compile("(\\d+)\\s*(?:件|个|只|台|本|支)");
        Matcher matcher = quantities.matcher(clause);
        List<StockClaim> claims = new ArrayList<>();
        while (matcher.find()) {
            claims.add(new StockClaim(new BigInteger(matcher.group(1)), matcher.start(1)));
        }
        return claims;
    }

    private static boolean policiesAreGrounded(String answer, List<PolicyFact> policies, List<ProductFact> products) {
        List<PolicyFact> facts = policies == null ? List.of() : policies;
        String policyText = facts.stream()
                .map(p -> p.title() + " " + p.content()).reduce("", (a, b) -> a + " " + b);
        String allowedNumericText = policyText + " " + productText(products);
        boolean policyHasDiscount = DISCOUNT_CLAIM.matcher(policyText).find();

        Integer cnLimit = firstInt(POLICY_CN_LIMIT, policyText);
        Integer enLimit = firstInt(POLICY_EN_LIMIT, policyText);
        Integer workdays = firstInt(POLICY_WORKDAYS, policyText);
        Integer shipHours = firstInt(SHIP_HOURS, policyText);
        Integer cancelHours = firstInt(AUTO_CANCEL_HOURS, policyText);
        Integer maxTimes = firstInt(MAX_TIMES, policyText);
        Integer keepWarmHours = firstInt(KEEP_WARM_HOURS, policyText);
        Set<String> allowedTemperatures = numbers(TEMPERATURE, allowedNumericText);
        boolean policyAllowsDishwasher = DISHWASHER_POSITIVE.matcher(policyText).find();

        for (String clause : CLAUSE_SPLIT.split(answer)) {
            if (clause.isBlank()) continue;
            if (!policyHasDiscount && DISCOUNT_CLAIM.matcher(clause).find()
                    && !NEGATION.matcher(clause).find()) {
                return false;
            }
            if (POSITIVE_7_DAY.matcher(clause).find() && policyText.contains("不支持7天无理由")) return false;
            if (UNSUPPORTED_SERVICE.matcher(clause).find() && policyText.contains("不支持")) return false;
            if (policyText.contains("开始发货后") && EARLY_AFTERSALE.matcher(clause).find()
                    && !NEGATION.matcher(clause).find()) {
                return false;
            }

            if (!charLimitsMatch(clause, cnLimit, enLimit)) return false;
            if (workdays != null) {
                if (anyDifferentNumber(ANSWER_WORKDAYS, clause, workdays)) return false;
                if (anyDifferentNumber(ANSWER_WORKDAY_DAYS, clause, workdays)) return false;
            }
            if (shipHours != null && anyDifferentNumber(SHIP_HOURS, clause, shipHours)) return false;
            if (cancelHours != null && anyDifferentNumber(AUTO_CANCEL_HOURS, clause, cancelHours)) return false;
            if (maxTimes != null && anyDifferentNumber(MAX_TIMES, clause, maxTimes)) return false;
            if (keepWarmHours != null && anyDifferentNumber(KEEP_WARM_HOURS, clause, keepWarmHours)) return false;

            if (policyAllowsDishwasher && DISHWASHER_NEGATIVE.matcher(clause).find()) return false;
            if (!policyText.contains("洗碗机") && DISHWASHER_POSITIVE.matcher(clause).find()) return false;

            for (String claimed : numbers(TEMPERATURE, clause)) {
                if (!allowedTemperatures.contains(claimed)) return false;
            }
        }
        return true;
    }

    private static boolean charLimitsMatch(String clause, Integer cnLimit, Integer enLimit) {
        Matcher matcher = ANSWER_CHAR_LIMIT.matcher(clause);
        while (matcher.find()) {
            int claimed = Integer.parseInt(matcher.group(1));
            String qualifier = matcher.group(2);
            if (qualifier.startsWith("中") && cnLimit != null && claimed != cnLimit) return false;
            if (qualifier.startsWith("英") && enLimit != null && claimed != enLimit) return false;
            if (qualifier.equals("字") && cnLimit != null && enLimit != null
                    && claimed != cnLimit && claimed != enLimit) {
                return false;
            }
        }
        return true;
    }

    private static boolean anyDifferentNumber(Pattern pattern, String text, int expected) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            if (Integer.parseInt(matcher.group(1)) != expected) return true;
        }
        return false;
    }

    private static Integer firstInt(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : null;
    }

    private static Set<String> numbers(Pattern pattern, String text) {
        Set<String> values = new LinkedHashSet<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            values.add(new BigDecimal(matcher.group(1)).stripTrailingZeros().toPlainString());
        }
        return values;
    }

    private static String productText(List<ProductFact> products) {
        if (products == null || products.isEmpty()) return "";
        StringBuilder text = new StringBuilder();
        for (ProductFact product : products) {
            text.append(' ').append(product.name()).append(' ').append(product.description());
            if (product.attributes() != null) {
                for (Map.Entry<String, String> attribute : product.attributes().entrySet()) {
                    text.append(' ').append(attribute.getKey()).append(' ').append(attribute.getValue());
                }
            }
        }
        return text.toString();
    }

    private record Amount(BigDecimal value, int start) {
    }

    private record StockClaim(BigInteger value, int start) {
    }

    private record PositionedProduct(ProductFact fact, int index) {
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
