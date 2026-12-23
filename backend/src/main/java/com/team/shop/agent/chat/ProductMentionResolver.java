package com.team.shop.agent.chat;

import com.team.shop.agent.tools.ProductFact;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Returns only available products that are the conversation subject or are actually mentioned in the answer. */
@Component
public class ProductMentionResolver {
    private static final Pattern PARENTHETICAL = Pattern.compile("[（(][^）)]*[）)]");
    private static final Pattern FIXTURE_PREFIX = Pattern.compile("^(?:ag048|demo)[-_\\s]*");
    private static final Pattern COMMON_PREFIX = Pattern.compile(
            "^(?:专属|标准|手工|低库存|零库存自动下架|手动下架|无图无属性可选字段|拍卖防回归对照|测试)[-_\\s]*");
    private static final Pattern HAN_ALNUM_BOUNDARY = Pattern.compile(
            "(?<=\\p{IsHan})(?=[0-9a-z])|(?<=[0-9a-z])(?=\\p{IsHan})");
    private static final Set<String> GENERIC = Set.of("商品", "对照", "测试", "可选字段", "礼盒", "款");

    public List<String> resolve(String answer, List<ProductFact> facts, String contextProductId) {
        if (facts == null || facts.isEmpty()) return List.of();
        String text = normalize(answer);
        String context = contextProductId == null ? null : contextProductId.strip();
        Set<String> ids = new LinkedHashSet<>();
        if (context != null && !context.isEmpty()) {
            facts.stream().filter(ProductFact::available).filter(f -> f.id().equals(context))
                    .findFirst().ifPresent(f -> ids.add(f.id()));
        }

        Map<String, List<ProductFact>> families = facts.stream()
                .filter(ProductFact::available)
                .filter(f -> f.spuCode() != null && !f.spuCode().isBlank())
                .collect(Collectors.groupingBy(ProductFact::spuCode));
        for (ProductFact fact : facts) {
            if (!fact.available() || ids.contains(fact.id())) continue;
            List<ProductFact> family = families.getOrDefault(fact.spuCode(), List.of(fact));
            boolean mentioned;
            if (family.size() > 1) {
                Set<String> distinctValues = distinctValues(fact, family);
                boolean anyDistinctValueMentioned = family.stream()
                        .map(member -> distinctValues(member, family))
                        .flatMap(Set::stream)
                        .anyMatch(value -> contains(text, value));
                mentioned = anyDistinctValueMentioned
                        ? distinctValues.stream().anyMatch(value -> contains(text, value))
                        : mentions(answer, fact);
            } else {
                mentioned = mentions(answer, fact);
            }
            if (mentioned) ids.add(fact.id());
        }
        return List.copyOf(ids);
    }

    public static boolean mentions(String text, ProductFact fact) {
        String answer = normalize(text);
        if (answer.isEmpty() || fact == null) return false;
        for (String candidate : identityCandidates(fact)) {
            if (contains(answer, candidate)) return true;
        }
        return contains(answer, normalize(fact.priceYuan()));
    }

    /** Like {@link #mentions} but never treats a number that happens to equal a price as a product identity. */
    public static boolean identifies(String text, ProductFact fact) {
        String answer = normalize(text);
        if (answer.isEmpty() || fact == null) return false;
        for (String candidate : identityCandidates(fact)) {
            if (contains(answer, candidate)) return true;
        }
        return false;
    }

    /** First identity mention in the text, or -1. Used to preserve the order of "分别" claims. */
    public static int firstMentionIndex(String text, ProductFact fact) {
        String answer = normalize(text);
        if (answer.isEmpty() || fact == null) return -1;
        int first = Integer.MAX_VALUE;
        for (String candidate : identityCandidates(fact)) {
            int index = answer.indexOf(candidate);
            if (index >= 0 && index < first) first = index;
        }
        return first == Integer.MAX_VALUE ? -1 : first;
    }

    private static Set<String> distinctValues(ProductFact fact, List<ProductFact> family) {
        Set<String> others = new HashSet<>();
        for (ProductFact member : family) {
            if (member == fact) continue;
            if (member.attributes() != null) {
                member.attributes().values().forEach(value -> others.add(normalize(value)));
            }
            others.add(normalize(member.priceYuan()));
        }
        Set<String> result = new LinkedHashSet<>();
        if (fact.attributes() != null) {
            for (String value : fact.attributes().values()) {
                String normalized = normalize(value);
                if (normalized.length() >= 2 && !others.contains(normalized)) result.add(normalized);
            }
        }
        String price = normalize(fact.priceYuan());
        if (!price.isEmpty() && !others.contains(price)) result.add(price);
        return result;
    }

    private static Set<String> identityCandidates(ProductFact fact) {
        Set<String> candidates = new LinkedHashSet<>();
        addBaseCandidates(candidates, fact.name());
        addCandidate(candidates, fact.sku());
        addCandidate(candidates, fact.spuCode());
        if (fact.attributes() != null) {
            for (String value : fact.attributes().values()) addCandidateWithParts(candidates, value);
        }
        return candidates;
    }

    private static void addBaseCandidates(Set<String> out, String rawName) {
        String name = normalize(rawName);
        if (name.isEmpty()) return;
        addCandidate(out, name);
        String withoutParenth = normalize(PARENTHETICAL.matcher(name).replaceAll(" "));
        addCandidate(out, withoutParenth);
        String stripped = FIXTURE_PREFIX.matcher(withoutParenth).replaceFirst("").strip();
        addCandidate(out, stripped);
        for (String part : stripped.split("[-—–\\s]+")) addCandidateWithParts(out, part);
        String reduced = stripped;
        for (int i = 0; i < 3; i++) {
            String next = COMMON_PREFIX.matcher(reduced).replaceFirst("").strip();
            if (next.equals(reduced)) break;
            reduced = next;
            addCandidate(out, reduced);
            for (String part : reduced.split("[-—–\\s]+")) addCandidateWithParts(out, part);
        }
    }

    private static void addCandidateWithParts(Set<String> out, String value) {
        String normalized = normalize(value);
        addCandidate(out, normalized);
        for (String part : HAN_ALNUM_BOUNDARY.split(normalized)) {
            if (!part.chars().allMatch(Character::isDigit)) addCandidate(out, part);
        }
    }

    private static void addCandidate(Set<String> out, String value) {
        String normalized = normalize(value);
        if (normalized.length() >= 2 && !GENERIC.contains(normalized) && !normalized.equals("ag048")
                && !normalized.equals("demo")) {
            out.add(normalized);
        }
    }

    private static String normalize(String value) {
        if (value == null) return "";
        return Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).strip();
    }

    private static boolean contains(String text, String candidate) {
        if (candidate == null || candidate.length() < 2) return false;
        return text.contains(candidate);
    }
}
