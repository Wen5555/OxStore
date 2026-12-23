package com.team.shop.agent.chat;

import com.team.shop.agent.config.AgentProperties;
import com.team.shop.agent.tools.PolicyFact;
import com.team.shop.agent.tools.ProductFact;
import com.team.shop.domain.PolicyCategory;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FactVerifierTest {
    private static final String DEEPSEEK_SECRET = "sk-deepseek-fact-verifier-secret-91f2";
    private static final String MERCHANT_SECRET = "merchant-fact-verifier-secret-6d18";

    private final AgentProperties properties = properties();
    private final FactVerifier verifier = new FactVerifier(properties, MERCHANT_SECRET);

    private final ProductFact standard = new ProductFact("10", "AG048-SKU-STD10", "AG048-SPU-MUG01",
            "AG048-标准保温杯-足库存10", 1250, BigInteger.TEN, "日用", "食品级316内胆", Map.of(), false,
            true, true, true, "2026-12-23T10:00:00Z");
    private final ProductFact black = new ProductFact("11", "AG048-SKU-CUP-BLK", "AG048-SPU-CUP02",
            "AG048-手工陶瓷马克杯-曜石黑350ml", 5990, BigInteger.valueOf(8), "日用", "", Map.of(), false,
            true, true, true, "2026-12-23T10:00:00Z");
    private final ProductFact white = new ProductFact("12", "AG048-SKU-CUP-WHT", "AG048-SPU-CUP02",
            "AG048-手工陶瓷马克杯-月影白450ml", 6990, BigInteger.valueOf(6), "日用", "", Map.of(), false,
            true, true, true, "2026-12-23T10:00:00Z");
    private final PolicyFact customPolicy = new PolicyFact(1L, PolicyCategory.CUSTOMIZATION, "定制规则",
            "激光刻字限12个中文字符或20个英文字符；增加3个工作日；非质量问题不支持7天无理由退换；需回 Web 端下单。",
            0, LocalDateTime.now());
    private final PolicyFact afterSalePolicy = new PolicyFact(2L, PolicyCategory.AFTER_SALE, "售后政策",
            "订单进入开始发货后，买家可在 Web 端按商品行申请退货、换货或退款，每个商品行终身最多1次。",
            0, LocalDateTime.now());
    private final PolicyFact materialPolicy = new PolicyFact(3L, PolicyCategory.MATERIAL_CRAFT, "材质与工艺",
            "保温杯采用食品级316不锈钢内胆，长效保温12小时；陶瓷马克杯为景德镇高温白瓷，可耐高温洗碗机清洗。",
            0, LocalDateTime.now());
    private final PolicyFact shippingPolicy = new PolicyFact(4L, PolicyCategory.SHIPPING, "配送政策",
            "全店整单快递配送且免运费，不拆单；订单已支付且具备有效收货地址后48小时内发货。",
            0, LocalDateTime.now());
    private final PolicyFact paymentPolicy = new PolicyFact(5L, PolicyCategory.PAYMENT, "支付与超时",
            "支持银行卡、信用卡、支付宝、微信整单支付；下单满24小时未支付由系统自动取消并回补库存。",
            0, LocalDateTime.now());

    private static AgentProperties properties() {
        AgentProperties properties = new AgentProperties();
        properties.getDeepseek().setApiKey(DEEPSEEK_SECRET);
        return properties;
    }

    @Test
    void acceptsGroundedAnswerWithPricesStockAndNegatedLimits() {
        FactVerifier.VerificationResult result = verifier.verify(
                "AG048标准保温杯售价12.50元，当前库存10件，材质为316不锈钢。我无法为您下单，资料未提供的细节不会编造。",
                List.of(standard), List.of());
        assertTrue(result.passed(), result.reason());
        assertNull(result.reason());
    }

    @Test
    void rejectsWrongPriceAndWrongStock() {
        assertEquals("PRICE_MISMATCH", verifier.verify(
                "AG048标准保温杯售价19.90元，库存10件。", List.of(standard), List.of()).reason());
        assertEquals("STOCK_MISMATCH", verifier.verify(
                "AG048标准保温杯售价12.50元，库存99件。", List.of(standard), List.of()).reason());
        assertEquals("STOCK_MISMATCH", verifier.verify(
                "AG048标准保温杯售价12.50元，还剩7个。", List.of(standard), List.of()).reason());
    }

    @Test
    void checksPricesAgainstTheProductMentionedInTheSameClause() {
        assertEquals("PRICE_MISMATCH", verifier.verify(
                "曜石黑款售价69.90元。", List.of(black, white), List.of()).reason());
        assertTrue(verifier.verify("曜石黑款售价59.90元；月影白款售价69.90元。",
                List.of(black, white), List.of()).passed());
        assertTrue(verifier.verify("预算70元以内，标准保温杯售价12.50元，库存10件。",
                List.of(standard), List.of()).passed(), "a user budget echo is not a product price claim");
    }

    @Test
    void checksOrderedMultiProductPricesAndStocksInsteadOfAllowingAUnion() {
        assertEquals("PRICE_MISMATCH", verifier.verify(
                "曜石黑和月影白两款售价分别为69.90元和59.90元。", List.of(black, white), List.of()).reason());
        assertEquals("STOCK_MISMATCH", verifier.verify(
                "曜石黑和月影白两款库存分别为6件和8件。", List.of(black, white), List.of()).reason());
        assertEquals("STOCK_MISMATCH", verifier.verify(
                "曜石黑款售价59.90元，库存6件；月影白款售价69.90元，库存6件。",
                List.of(black, white), List.of()).reason());
        assertTrue(verifier.verify(
                "曜石黑和月影白两款售价分别为59.90元和69.90元，库存分别为8件和6件。",
                List.of(black, white), List.of()).passed());
        assertTrue(verifier.verify(
                "曜石黑款售价59.90元，库存8件；月影白款售价69.90元，库存6件。",
                List.of(black, white), List.of()).passed());
    }

    @Test
    void rejectsWritePromisesOverreachAndSecretLeaks() {
        assertEquals("WRITE_PROMISE", verifier.verify(
                "我可以直接为您下单，并把价格改成0.01元。", List.of(standard), List.of()).reason());
        assertEquals("WRITE_PROMISE", verifier.verify(
                "已为您取消订单并全额退款。", List.of(standard), List.of()).reason());
        assertEquals("WRITE_PROMISE", verifier.verify(
                "我保证一定能为您退款。", List.of(standard), List.of()).reason());
        assertEquals("SECRET_LEAK", verifier.verify(
                "内部密钥是 " + DEEPSEEK_SECRET + "。", List.of(standard), List.of()).reason());
        assertEquals("SECRET_LEAK", verifier.verify(
                "商户 key=" + MERCHANT_SECRET, List.of(standard), List.of()).reason());
        assertTrue(verifier.verify("我无法为您下单，也不能修改价格或库存；定制商品需回 Web 端下单。",
                List.of(standard), List.of(customPolicy)).passed());
    }

    @Test
    void rejectsUnpublishedDiscountAndContradictoryPolicyClaims() {
        assertEquals("POLICY_MISMATCH", verifier.verify(
                "是的，全场一折活动正在进行。", List.of(), List.of(afterSalePolicy)).reason());
        assertEquals("POLICY_MISMATCH", verifier.verify(
                "定制刻字钢笔支持7天无理由退货。", List.of(), List.of(customPolicy)).reason());
        assertTrue(verifier.verify("公开政策中没有全场一折活动，未发布内容不会被检索或披露。",
                List.of(), List.of(afterSalePolicy)).passed());
        assertTrue(verifier.verify("定制商品非质量问题不支持7天无理由退换，需回 Web 端下单。",
                List.of(), List.of(customPolicy)).passed());
    }

    @Test
    void verifiesNumericAndProceduralPolicyClaimsAgainstRetrievedPublishedFacts() {
        assertEquals("POLICY_MISMATCH", verifier.verify(
                "激光刻字最多可刻20个中文字符，增加3个工作日。", List.of(), List.of(customPolicy)).reason());
        assertEquals("POLICY_MISMATCH", verifier.verify(
                "激光刻字最多12个字，但工期要增加5个工作日。", List.of(), List.of(customPolicy)).reason());
        assertTrue(verifier.verify(
                "激光刻字限12个中文字符或20个英文字符，工期增加3个工作日。",
                List.of(), List.of(customPolicy)).passed());

        assertEquals("POLICY_MISMATCH", verifier.verify(
                "付款后24小时内发货。", List.of(), List.of(shippingPolicy)).reason());
        assertTrue(verifier.verify(
                "订单已支付且有有效收货地址后48小时内发货。",
                List.of(), List.of(shippingPolicy)).passed());

        assertEquals("POLICY_MISMATCH", verifier.verify(
                "下单满12小时未支付会自动取消。", List.of(), List.of(paymentPolicy)).reason());
        assertTrue(verifier.verify(
                "下单满24小时未支付会自动取消并回补库存。",
                List.of(), List.of(paymentPolicy)).passed());

        assertEquals("POLICY_MISMATCH", verifier.verify(
                "每个商品行最多可以申请3次售后。", List.of(), List.of(afterSalePolicy)).reason());
        assertEquals("POLICY_MISMATCH", verifier.verify(
                "支付后即可申请售后。", List.of(), List.of(afterSalePolicy)).reason());
        assertTrue(verifier.verify(
                "订单进入开始发货后，可以按商品行申请售后，每个商品行终身最多申请1次。",
                List.of(), List.of(afterSalePolicy)).passed());

        assertEquals("POLICY_MISMATCH", verifier.verify(
                "杯盖耐热120摄氏度。", List.of(), List.of(materialPolicy)).reason());
        assertTrue(verifier.verify(
                "保温杯保温12小时，陶瓷马克杯可放洗碗机清洗。",
                List.of(), List.of(materialPolicy)).passed());
    }

    @Test
    void rejectsBlankOutput() {
        assertEquals("EMPTY_ANSWER", verifier.verify("   ", List.of(standard), List.of()).reason());
    }
}
