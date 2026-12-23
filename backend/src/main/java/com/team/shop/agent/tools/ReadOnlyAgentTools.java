package com.team.shop.agent.tools;

import com.team.shop.domain.PolicyCategory;
import com.team.shop.domain.ProductStatus;
import com.team.shop.domain.SellingMode;
import com.team.shop.entity.LogisticsCarrier;
import com.team.shop.entity.MerchantPolicy;
import com.team.shop.entity.Product;
import com.team.shop.repository.LogisticsCarrierRepository;
import com.team.shop.repository.MerchantPolicyRepository;
import com.team.shop.repository.ProductRepository;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * AG-040: the only four retrieval tools allowed to feed the guide model.
 * These methods never write; knowledge retrieval uses only the repository's {@code PublishedTrue} queries.
 */
@Service
@Transactional(readOnly = true)
public class ReadOnlyAgentTools {
    private static final String WEB_ORDER_HINT = "需回 Web 端下单";
    private static final Pattern RUNS = Pattern.compile("[a-z0-9]+|\\p{IsHan}+");
    private static final Map<PolicyCategory, List<String>> POLICY_KEYWORDS = policyKeywords();
    /** Common commerce/question words are not product evidence; removing them prevents false recommendations. */
    private static final Set<String> STOP_TOKENS = Set.of(
            "商品", "订单", "库存", "支付", "付款", "下单", "购买", "取消", "售后", "服务", "政策", "规则",
            "现在", "多少", "多久", "可以", "是否", "支持", "需要", "什么", "怎么", "哪些", "哪种", "哪个",
            "你们", "我们", "商城", "商家", "智能体", "价格", "售价", "单价", "优惠", "活动", "补贴", "测试",
            "这个", "那个", "目前", "还有", "分别", "一下", "请问", "告诉", "介绍", "关于", "有货", "缺货",
            "售罄", "下架", "在售", "时候", "工作", "小时", "额外", "增加", "运费", "配送", "快递", "物流",
            "承运商", "线上", "线下", "货到", "到付", "部分", "整单", "退货", "换货", "退款", "申请", "条件",
            "当面", "交付", "拆成", "两个", "划算", "更大", "比较", "对比", "区别", "具体", "一般", "满足",
            "怎么下", "么下", "单后", "如果", "忘记", "自动", "怎样", "会怎", "么样", "是不是", "有没", "没有",
            "店里", "卖多", "少钱", "少个", "个英", "文字", "字符", "中文字", "英文", "字母", "中文", "自由",
            "支持自", "持自", "以下", "以上", "以内", "多少件", "少件", "多久能", "久能", "几天", "最多", "能刻",
            "ag048", "demo"
    );

    private final ProductRepository products;
    private final MerchantPolicyRepository policies;
    private final LogisticsCarrierRepository carriers;

    public ReadOnlyAgentTools(ProductRepository products, MerchantPolicyRepository policies,
                              LogisticsCarrierRepository carriers) {
        this.products = products;
        this.policies = policies;
        this.carriers = carriers;
    }

    public Optional<ProductFact> getProductFactById(String productId) {
        Long id = parseId(productId);
        if (id == null) return Optional.empty();
        return products.findById(id)
                .filter(product -> !product.isAuction())
                .map(this::toProductFact);
    }

    public List<ProductFact> searchOnlineProducts(String question, int limit) {
        if (question == null || question.isBlank() || limit <= 0) return List.of();
        Set<String> queryTokens = searchTokens(question);
        if (queryTokens.isEmpty()) return List.of();

        List<Scored<ProductFact>> scored = new ArrayList<>();
        for (Product product : products.findAllByStatusOrderByPublishedAtDescIdDesc(ProductStatus.ONLINE)) {
            if (product.isAuction() || product.getSellingMode() != SellingMode.FIXED_PRICE
                    || product.getStock() == null || product.getStock().signum() <= 0) {
                continue;
            }
            ProductFact fact = toProductFact(product);
            int score = score(queryTokens, productSearchTokens(product, fact));
            if (score > 0) scored.add(new Scored<>(fact, score));
        }
        return scored.stream()
                .sorted(Comparator.comparingInt(Scored<ProductFact>::score).reversed()
                        .thenComparingLong(item -> parseLongOrMax(item.value().id())))
                .limit(limit)
                .map(Scored::value)
                .toList();
    }

    public List<PolicyFact> retrieveMerchantKnowledge(String question, int limit) {
        if (question == null || question.isBlank() || limit <= 0) return List.of();
        String query = question.strip();
        Set<String> queryTokens = searchTokens(query);
        List<Scored<PolicyFact>> scored = new ArrayList<>();
        for (MerchantPolicy policy : policies.findByPublishedTrueOrderByCategoryAscIdAsc()) {
            int score = policyScore(query, queryTokens, policy);
            if (score > 0) {
                scored.add(new Scored<>(new PolicyFact(policy.getId(), policy.getCategory(), policy.getTitle(),
                        policy.getContent(), policy.getVersion(), policy.getUpdatedAt()), score));
            }
        }
        return scored.stream()
                .sorted(Comparator.comparingInt(Scored<PolicyFact>::score).reversed())
                .limit(limit)
                .map(Scored::value)
                .toList();
    }

    public List<CarrierFact> listLogisticsCarriers() {
        return carriers.findAllByOrderBySortOrderAscCodeAsc().stream()
                .map(carrier -> new CarrierFact(carrier.getCode(), carrier.getName(), carrier.getSortOrder()))
                .toList();
    }

    private ProductFact toProductFact(Product product) {
        String description = Jsoup.parse(product.getDescription() == null ? "" : product.getDescription()).text();
        if (product.isRequiresCustomization() && !description.contains(WEB_ORDER_HINT)) {
            description = (description + " " + WEB_ORDER_HINT).strip();
        }
        Map<String, String> attributes;
        try {
            attributes = product.getAttributes();
        } catch (IllegalStateException unreadable) {
            attributes = Map.of();
        }
        boolean online = product.getStatus() == ProductStatus.ONLINE;
        boolean fixedPrice = product.getSellingMode() == SellingMode.FIXED_PRICE;
        boolean available = online && fixedPrice && product.getStock() != null && product.getStock().signum() > 0;
        String category = product.getCategory() == null ? "" : product.getCategory().getName();
        return new ProductFact(
                String.valueOf(product.getId()), product.getSku(), product.getSpuCode(), product.getName(),
                toCents(product.getPrice()), product.getStock(), category, description, attributes,
                product.isRequiresCustomization(), online, fixedPrice, available,
                com.team.shop.domain.BusinessTime.toIsoUtc(product.getUpdatedAt()));
    }

    private static long toCents(BigDecimal price) {
        if (price == null) return 0L;
        return price.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    private static Long parseId(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            long id = Long.parseLong(value.strip());
            return id > 0 ? id : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static long parseLongOrMax(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return Long.MAX_VALUE;
        }
    }

    private static Set<String> productSearchTokens(Product product, ProductFact fact) {
        StringBuilder text = new StringBuilder();
        text.append(fact.name()).append(' ').append(fact.sku()).append(' ').append(fact.spuCode()).append(' ')
                .append(fact.category()).append(' ').append(fact.description()).append(' ').append(fact.id());
        for (Map.Entry<String, String> attribute : fact.attributes().entrySet()) {
            text.append(' ').append(attribute.getKey()).append(' ');
            text.append(attribute.getValue()).append(' ');
        }
        return searchTokens(text.toString());
    }

    private static int policyScore(String query, Set<String> queryTokens, MerchantPolicy policy) {
        int score = 0;
        for (String keyword : POLICY_KEYWORDS.getOrDefault(policy.getCategory(), List.of())) {
            if (query.contains(keyword)) score += 4;
        }
        Set<String> policyTokens = searchTokens(policy.getCategory().name() + " " + policy.getTitle() + " "
                + policy.getContent());
        score += score(queryTokens, policyTokens);
        return score;
    }

    private static int score(Set<String> queryTokens, Set<String> documentTokens) {
        int score = 0;
        for (String token : queryTokens) {
            if (documentTokens.contains(token)) score += Math.max(1, token.codePointCount(0, token.length()) - 1);
        }
        return score;
    }

    private static Set<String> searchTokens(String value) {
        if (value == null || value.isBlank()) return Set.of();
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        Set<String> tokens = new LinkedHashSet<>();
        Matcher matcher = RUNS.matcher(normalized);
        while (matcher.find()) {
            String run = matcher.group();
            if (isAsciiAlphanumeric(run)) {
                if (run.length() >= 2 && !STOP_TOKENS.contains(run)) tokens.add(run);
                continue;
            }
            int[] cps = run.codePoints().toArray();
            for (int n = 2; n <= 3; n++) {
                for (int i = 0; i + n <= cps.length; i++) {
                    String token = new String(cps, i, n);
                    if (!STOP_TOKENS.contains(token)) tokens.add(token);
                }
            }
        }
        return tokens;
    }

    private static boolean isAsciiAlphanumeric(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || (c > '9' && c < 'a') || c > 'z') return false;
        }
        return true;
    }

    private static Map<PolicyCategory, List<String>> policyKeywords() {
        Map<PolicyCategory, List<String>> map = new EnumMap<>(PolicyCategory.class);
        map.put(PolicyCategory.CUSTOMIZATION, List.of(
                "定制", "刻字", "工期", "钢笔", "7天无理由", "七天无理由", "无理由退换", "制作工期", "加字"));
        map.put(PolicyCategory.MATERIAL_CRAFT, List.of(
                "材质", "工艺", "釉面", "釉", "洗碗机", "耐热", "杯盖", "内胆", "不锈钢", "陶瓷", "白瓷",
                "拉坯", "材质工艺", "保温时长"));
        map.put(PolicyCategory.SHIPPING, List.of(
                "物流", "快递", "配送", "发货", "运费", "拆单", "承运商", "当面交付", "收货地址", "补地址",
                "拆成", "寄送"));
        map.put(PolicyCategory.PAYMENT, List.of(
                "支付", "付款", "银行卡", "信用卡", "支付宝", "微信", "货到付款", "线下付款", "超时",
                "24小时", "自动取消", "回补库存", "整单支付", "部分支付", "先支付"));
        map.put(PolicyCategory.AFTER_SALE, List.of(
                "售后", "退货", "换货", "退款", "商品行", "终身", "开始发货后", "售后申请", "补贴活动",
                // 口语问法
                "能退", "可以退", "退吗", "退掉", "退换", "不想要", "不满意", "质量问题"));
        return map;
    }

    private record Scored<T>(T value, int score) {
    }
}
