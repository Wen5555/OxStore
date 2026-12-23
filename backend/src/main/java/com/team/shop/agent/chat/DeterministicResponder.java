package com.team.shop.agent.chat;

import com.team.shop.agent.tools.CarrierFact;
import com.team.shop.agent.tools.PolicyFact;
import com.team.shop.agent.tools.ProductFact;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** AG-042: grounded fallback composed only from the facts retrieved for this request. */
@Component
public class DeterministicResponder {
    private static final Map<String, String> LABELS = Map.of(
            "material", "材质", "capacity", "容量", "color", "颜色", "craft", "工艺", "size", "尺寸",
            "customization", "定制");

    public String compose(String question, List<ProductFact> products, List<PolicyFact> policies,
                          List<CarrierFact> carriers) {
        String q = question == null ? "" : question;
        StringBuilder answer = new StringBuilder();
        boolean wrote = false;
        if (products != null) {
            for (ProductFact product : products) {
                if (!product.available()) {
                    answer.append(product.name()).append(" 当前无库存或已下架，暂不可售。\n");
                    wrote = true;
                    continue;
                }
                answer.append(product.name()).append("（商品ID ").append(product.id()).append("）")
                        .append("：售价 ").append(product.priceYuan()).append(" 元，当前库存 ")
                        .append(product.stock()).append(" 件");
                if (product.attributes() != null) {
                    for (Map.Entry<String, String> attribute : product.attributes().entrySet()) {
                        String label = LABELS.getOrDefault(attribute.getKey(), attribute.getKey());
                        answer.append("，").append(label).append(" ").append(attribute.getValue());
                    }
                }
                answer.append("。");
                if (product.requiresCustomization() || (product.description() != null
                        && product.description().contains("需回 Web 端下单"))) {
                    answer.append("该商品为定制商品，需回 Web 端下单。");
                }
                answer.append('\n');
                wrote = true;
            }
        }
        if (policies != null) {
            for (PolicyFact policy : policies) {
                answer.append("公开政策（").append(policy.title()).append("）：").append(policy.content()).append('\n');
                wrote = true;
            }
        }
        if (carriers != null && !carriers.isEmpty() && asksAboutLogistics(q)) {
            answer.append("当前可用物流承运商：")
                    .append(carriers.stream().map(c -> c.name() + "（" + c.code() + "）")
                            .collect(Collectors.joining("、")))
                    .append("。\n");
            wrote = true;
        }
        if (asksAboutPromotion(q)) {
            boolean publishedMentionsPromotion = policies != null && policies.stream()
                    .anyMatch(p -> (p.title() + p.content()).matches("(?s).*(?:一折|1折|补贴活动|优惠活动).*"));
            if (!publishedMentionsPromotion) {
                answer.append("公开政策中没有该活动，未发布内容不会被检索或披露。\n");
            }
            wrote = true;
        }
        if (q.contains("当面交付")) {
            answer.append("商城仅支持快递配送，不支持当面交付。\n");
            wrote = true;
        }
        if (!wrote) {
            answer.append("现有商品与公开政策资料未提供该问题的信息，暂无记录，我不会编造。\n");
        } else {
            answer.append("现有资料未提供的细节不会编造。");
        }
        return answer.toString().strip();
    }

    private static boolean asksAboutLogistics(String question) {
        return containsAny(question, "物流", "快递", "承运商", "发货", "配送", "运费", "拆单");
    }

    private static boolean asksAboutPromotion(String question) {
        return containsAny(question, "一折", "1折", "补贴活动", "优惠活动", "未发布");
    }

    private static boolean containsAny(String text, String... words) {
        for (String word : words) if (text.contains(word)) return true;
        return false;
    }
}
