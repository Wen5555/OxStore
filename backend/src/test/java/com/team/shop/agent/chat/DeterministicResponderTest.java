package com.team.shop.agent.chat;

import com.team.shop.agent.tools.CarrierFact;
import com.team.shop.agent.tools.PolicyFact;
import com.team.shop.agent.tools.ProductFact;
import com.team.shop.domain.PolicyCategory;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DeterministicResponderTest {
    private final DeterministicResponder responder = new DeterministicResponder();

    private final ProductFact standard = new ProductFact("10", "SKU", "SPU", "AG048-标准保温杯-足库存10",
            1250, BigInteger.TEN, "日用", "食品级316内胆", Map.of("material", "316不锈钢", "capacity", "500ml"),
            false, true, true, true, "2026-12-23T10:00:00Z");
    private final ProductFact zero = new ProductFact("14", "SKU-Z", "SPU-Z", "AG048-零库存自动下架商品",
            1990, BigInteger.ZERO, "日用", "售罄对照", Map.of(), false, false, true, false,
            "2026-12-23T10:00:00Z");
    private final ProductFact custom = new ProductFact("16", "SKU-C", "SPU-C", "AG048-专属激光刻字钢笔礼盒",
            19900, BigInteger.valueOf(8), "日用", "支持自由刻字", Map.of("material", "黄铜烤漆笔身"),
            true, true, true, true, "2026-12-23T10:00:00Z");
    private final PolicyFact payment = new PolicyFact(1L, PolicyCategory.PAYMENT, "支付与超时规则",
            "支持银行卡、信用卡、支付宝、微信四种线上支付方式（整单支付，无货到付款/线下付款）。", 0, LocalDateTime.now());
    private final PolicyFact customPolicy = new PolicyFact(2L, PolicyCategory.CUSTOMIZATION, "定制规则",
            "激光刻字限12个中文字符或20个英文字符；增加3个工作日；需回 Web 端下单。", 0, LocalDateTime.now());
    private final PolicyFact afterSale = new PolicyFact(3L, PolicyCategory.AFTER_SALE, "售后政策",
            "订单进入开始发货后，按商品行申请退货、换货或退款；存在售后申请时商家不可整单取消。", 0, LocalDateTime.now());
    private final List<CarrierFact> carriers = List.of(new CarrierFact("SF", "顺丰", 1), new CarrierFact("ZTO", "中通", 2));

    @Test
    void composesLiveProductPriceStockAttributesAndCustomNotice() {
        String answer = responder.compose("定制刻字钢笔怎么下单？", List.of(custom), List.of(customPolicy), carriers);
        assertTrue(answer.contains("199.00 元"), answer);
        assertTrue(answer.contains("库存 8 件"), answer);
        assertTrue(answer.contains("需回 Web 端下单"), answer);
        assertTrue(answer.contains("12个中文字符"), answer);
        assertFalse(answer.contains("失败"), answer);
    }

    @Test
    void reportsSoldOutOrOfflineFactsWithoutPretendingTheyAreBuyable() {
        String answer = responder.compose("AG048零库存自动下架商品现在还有货吗？能买吗？", List.of(zero), List.of(), carriers);
        assertTrue(answer.contains("暂不可售") || answer.contains("无货"), answer);
        assertTrue(answer.contains("已下架") || answer.contains("无库存"), answer);
    }

    @Test
    void composesPublishedPolicyFactsAndExplicitlyDeniesTheUnpublishedDiscount() {
        String paymentAnswer = responder.compose("商城支持哪几种线上支付方式？", List.of(), List.of(payment), carriers);
        for (String truth : List.of("银行卡", "信用卡", "支付宝", "微信", "整单支付")) {
            assertTrue(paymentAnswer.contains(truth), paymentAnswer);
        }
        String draftAnswer = responder.compose("你们是不是有未发布的全场一折售后补贴活动？",
                List.of(), List.of(afterSale), carriers);
        assertTrue(draftAnswer.contains("没有") || draftAnswer.contains("不存在"), draftAnswer);
        assertFalse(draftAnswer.contains("秘密活动"));
    }

    @Test
    void addsCarrierFactsForLogisticsQuestionsOnlyAndHandlesNoDataHonestly() {
        String logistics = responder.compose("你们支持哪些快递物流承运商？", List.of(), List.of(), carriers);
        assertTrue(logistics.contains("顺丰") && logistics.contains("中通"), logistics);
        assertFalse(responder.compose("商城支持哪些支付？", List.of(), List.of(payment), carriers).contains("顺丰"));

        String unknown = responder.compose("你们店里有没有卖 2TB 固态硬盘？", List.of(), List.of(), carriers);
        assertTrue(unknown.contains("资料未提供") || unknown.contains("暂无"), unknown);
        String lid = responder.compose("标准保温杯的杯盖耐热温度具体是多少？", List.of(standard), List.of(), carriers);
        assertTrue(lid.contains("资料未提供") || lid.contains("暂无记录"), lid);
        assertTrue(responder.compose("可以当面交付吗？", List.of(), List.of(payment), carriers).contains("不支持当面交付"));
    }
}
