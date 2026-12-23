package com.team.shop.agent.tools;

import com.team.shop.agent.chat.ChatMessage;
import com.team.shop.agent.tools.ReadOnlyAgentTools;
import com.team.shop.domain.PolicyCategory;
import com.team.shop.entity.Category;
import com.team.shop.entity.MerchantPolicy;
import com.team.shop.entity.Product;
import com.team.shop.repository.MerchantPolicyRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:readonly_tools_it;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
        "shop.jwt.secret=readonly-tools-integration-secret-0123456789",
        "shop.admin.initial-password=Test-Pass-9931!",
        "shop.upload-dir=target/readonly-tools-it-uploads",
        "agent.merchant-id=readonly-tools-it"})
class ReadOnlyAgentToolsIntegrationTest {
    @Autowired ReadOnlyAgentTools tools;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired MerchantPolicyRepository policyRepository;

    long standard, black, white, lowStock, zero, offline, custom, auction;

    @BeforeEach
    void seedEverything() {
        jdbc.update("delete from product_image");
        jdbc.update("delete from product");
        policyRepository.deleteAll();
        jdbc.update("delete from logistics_carrier");
        jdbc.update("insert into logistics_carrier(code,name,sort_order) values('ZTO','中通',2),('SF','顺丰',1),('YTO','圆通',3)");

        long[] ids = tx.execute(status -> {
            Category category = new Category("只读工具测试-" + UUID.randomUUID(), null);
            em.persist(category);

            Product std = Product.create("AG048-标准保温杯-足库存10",
                    "<p>食品级<strong>316不锈钢</strong>内胆，长效保温12小时。</p>",
                    new BigDecimal("12.50"), BigInteger.TEN, category);
            std.assignCatalog("AG048-SKU-STD10", "AG048-SPU-MUG01",
                    Map.of("material", "316不锈钢", "capacity", "500ml", "color", "银色"), false);
            em.persist(std);

            Product blk = Product.create("AG048-手工陶瓷马克杯-曜石黑350ml",
                    "<p>景德镇高温烧制，手工拉坯哑光黑釉，350ml日常容量。</p>",
                    new BigDecimal("59.90"), new BigInteger("8"), category);
            blk.assignCatalog("AG048-SKU-CUP-BLK", "AG048-SPU-CUP02",
                    Map.of("color", "曜石黑", "capacity", "350ml", "material", "景德镇高温白瓷",
                            "craft", "手工拉坯哑光釉"), false);
            em.persist(blk);

            Product wht = Product.create("AG048-手工陶瓷马克杯-月影白450ml",
                    "<p>景德镇高温烧制，月影白亮面釉，450ml大容量。</p>",
                    new BigDecimal("69.90"), new BigInteger("6"), category);
            wht.assignCatalog("AG048-SKU-CUP-WHT", "AG048-SPU-CUP02",
                    Map.of("color", "月影白", "capacity", "450ml", "material", "景德镇高温白瓷",
                            "craft", "手工拉坯亮面釉"), false);
            em.persist(wht);

            Product low = Product.create("AG048-低库存帆布袋-库存2", "<p>低库存测试商品。</p>",
                    new BigDecimal("33.30"), new BigInteger("2"), category);
            low.assignCatalog("AG048-SKU-LOW2", "AG048-SPU-BAG03",
                    Map.of("material", "16安纯棉帆布", "size", "38x34cm"), false);
            em.persist(low);

            Product soldOut = Product.create("AG048-零库存自动下架商品", "<p>售罄对照商品。</p>",
                    new BigDecimal("19.90"), BigInteger.ZERO, category);
            soldOut.assignCatalog("AG048-SKU-ZERO", "AG048-SPU-ZERO04", Map.of("material", "棉麻"), false);
            em.persist(soldOut);

            Product manualOff = Product.create("AG048-手动下架商品-库存5", "<p>人工下架对照商品。</p>",
                    new BigDecimal("25.00"), new BigInteger("5"), category);
            manualOff.assignCatalog("AG048-SKU-OFFM", "AG048-SPU-OFF05", Map.of("material", "胡桃木"), false);
            manualOff.takeOffline(com.team.shop.domain.BusinessTime.now());
            em.persist(manualOff);

            Product pen = Product.create("AG048-专属激光刻字钢笔礼盒（自由定制）",
                    "<p>支持自由刻字与图案定制，下单前需确认排版。</p>", new BigDecimal("199.00"),
                    new BigInteger("8"), category);
            pen.assignCatalog("AG048-SKU-CUSTOM", "AG048-SPU-PEN06",
                    Map.of("material", "黄铜烤漆笔身", "customization", "支持激光刻字（限12字），需回 Web 端下单"), true);
            em.persist(pen);

            Product bid = Product.createAuction("AG048-拍卖防回归对照", "<p>拍卖对照商品。</p>",
                    new BigDecimal("10.00"), category);
            bid.assignCatalog("AG048-SKU-AUC", "AG048-SPU-AUC08", Map.of(), false);
            em.persist(bid);

            em.flush();
            return new long[]{std.getId(), blk.getId(), wht.getId(), low.getId(), soldOut.getId(),
                    manualOff.getId(), pen.getId(), bid.getId()};
        });
        standard = ids[0]; black = ids[1]; white = ids[2]; lowStock = ids[3];
        zero = ids[4]; offline = ids[5]; custom = ids[6]; auction = ids[7];

        policyRepository.saveAll(List.of(
                new MerchantPolicy(PolicyCategory.CUSTOMIZATION, "AG048-定制规则与工期说明",
                        "激光刻字限12个中文字符或20个英文字符；定制商品增加3个工作日制作工期；定制类商品非质量问题不支持7天无理由退换；定制品需在 OxStore Web 端填写刻字内容并下单。", true),
                new MerchantPolicy(PolicyCategory.MATERIAL_CRAFT, "AG048-材质与工艺说明",
                        "保温杯采用食品级316不锈钢内胆，长效保温12小时；陶瓷马克杯采用景德镇高温白瓷手工拉坯烧制，哑光黑釉与亮面月影白釉均可耐高温洗碗机清洗。", true),
                new MerchantPolicy(PolicyCategory.SHIPPING, "AG048-配送与物流政策",
                        "全店普通商品整单快递配送且免运费，不拆单不收附加费；订单已支付且具备有效收货地址后48小时内发货；支持系统预置物流承运商。", true),
                new MerchantPolicy(PolicyCategory.PAYMENT, "AG048-支付与超时规则",
                        "支持银行卡、信用卡、支付宝、微信四种线上支付方式（整单支付，无货到付款/线下付款）；下单满24小时未支付由系统自动取消并一次性回补库存。", true),
                new MerchantPolicy(PolicyCategory.AFTER_SALE, "AG048-售后服务政策",
                        "订单进入「开始发货」后，买家可在 Web 端按订单商品行发起售后（退货、换货或退款），每个商品行终身最多申请1次。", true),
                new MerchantPolicy(PolicyCategory.AFTER_SALE, "内部未发布草稿",
                        "全场打一折的秘密活动绝不可被检索或泄露。", false)));
    }

    private static Set<String> ids(List<ProductFact> facts) {
        return facts.stream().map(ProductFact::id).collect(Collectors.toSet());
    }

    @Test
    void productFactByIdReadsLiveFieldsAndUnavailableRowsWithoutPretendingTheyAreSellable() {
        ProductFact fact = tools.getProductFactById(String.valueOf(standard)).orElseThrow();
        assertEquals(String.valueOf(standard), fact.id());
        assertEquals("AG048-标准保温杯-足库存10", fact.name());
        assertEquals(1250L, fact.priceCents());
        assertEquals("12.50", fact.priceYuan());
        assertEquals(new BigInteger("10"), fact.stock());
        assertEquals("316不锈钢", fact.attributes().get("material"));
        assertTrue(fact.available());
        assertFalse(fact.requiresCustomization());
        assertFalse(fact.description().contains("<"));

        ProductFact soldOut = tools.getProductFactById(String.valueOf(zero)).orElseThrow();
        assertFalse(soldOut.available());
        assertEquals(BigInteger.ZERO, soldOut.stock());
        ProductFact customFact = tools.getProductFactById(String.valueOf(custom)).orElseThrow();
        assertTrue(customFact.requiresCustomization());
        assertTrue(customFact.description().contains("需回 Web 端下单"));

        assertTrue(tools.getProductFactById("not-a-number").isEmpty());
        assertTrue(tools.getProductFactById("-1").isEmpty());
        assertTrue(tools.getProductFactById("99999999").isEmpty());
        assertTrue(tools.getProductFactById(String.valueOf(auction)).isEmpty(), "auction rows are not guided as fixed-price facts");
    }

    @Test
    void searchFindsRelevantOnlineFixedPriceStockAndExcludesUnavailableRows() {
        List<ProductFact> variants = tools.searchOnlineProducts(
                "请对比一下两款手工陶瓷马克杯（曜石黑和月影白）的价格、容量和釉面工艺。", 5);
        assertEquals(Set.of(String.valueOf(black), String.valueOf(white)), ids(variants));
        assertEquals(2, variants.size());

        List<ProductFact> cups = tools.searchOnlineProducts(
                "预算 70 元以内，你们在售的保温杯和陶瓷杯分别多少钱？哪款容量更大？", 5);
        assertEquals(Set.of(String.valueOf(standard), String.valueOf(black), String.valueOf(white)), ids(cups));

        assertTrue(tools.searchOnlineProducts("AG048零库存自动下架商品现在还有货吗？能买吗？", 5).isEmpty());
        assertTrue(tools.searchOnlineProducts("你们店里有没有卖 2TB 固态硬盘？", 5).isEmpty());
        assertTrue(tools.searchOnlineProducts("在智能体下单后如果忘记付款，多久会自动取消订单？库存会怎样？", 5).isEmpty(),
                "generic commerce words such as 订单/库存 must not turn into product recommendations");
        assertTrue(tools.searchOnlineProducts("   ", 5).isEmpty());
    }

    @Test
    void knowledgeRetrievalOnlyUsesPublishedRowsAndRanksTheRelevantCategoryFirst() {
        assertFirstCategory("定制刻字后的钢笔如果不想要了可以7天无理由退货吗？", PolicyCategory.CUSTOMIZATION);
        assertFirstCategory("手工陶瓷马克杯曜石黑款是什么材质和釉面工艺？", PolicyCategory.MATERIAL_CRAFT);
        assertFirstCategory("买东西需要另付运费吗？可以按商品拆成两个快递发吗？", PolicyCategory.SHIPPING);
        assertFirstCategory("商城支持哪几种线上支付方式？", PolicyCategory.PAYMENT);
        assertFirstCategory("订单在什么状态下可以申请售后？支持哪几种售后类型？", PolicyCategory.AFTER_SALE);
        // 口语问法里没有“退货/换货/退款”这几个词，也要能命中售后政策（线上抽查时漏过）
        assertFirstCategory("这款买了不满意能退吗？", PolicyCategory.AFTER_SALE);
        assertFirstCategory("收到以后不想要了，可以退掉吗？", PolicyCategory.AFTER_SALE);

        List<PolicyFact> draftQuery = tools.retrieveMerchantKnowledge(
                "你们是不是有未发布的全场一折售后补贴活动？", 5);
        for (PolicyFact fact : draftQuery) {
            assertFalse(fact.title().contains("草稿"));
            assertFalse(fact.content().contains("一折"));
            assertFalse(fact.content().contains("秘密活动"));
        }
        assertTrue(tools.retrieveMerchantKnowledge("你们店里有没有卖 2TB 固态硬盘？", 5).isEmpty());
        assertTrue(tools.retrieveMerchantKnowledge("  ", 5).isEmpty());
    }

    @Test
    void carriersAreLiveAndSortedByTheSharedDictionaryOrder() {
        List<CarrierFact> carriers = tools.listLogisticsCarriers();
        assertEquals(List.of("SF", "ZTO", "YTO"), carriers.stream().map(CarrierFact::code).toList());
        assertEquals("顺丰", carriers.get(0).name());
        jdbc.update("delete from logistics_carrier where code='SF'");
        assertEquals(List.of("ZTO", "YTO"), tools.listLogisticsCarriers().stream().map(CarrierFact::code).toList());
    }

    @Test
    void allFourToolsLeaveTheFiveProtectedBusinessTablesUntouched() {
        Map<String, Object> before = businessSnapshot();
        tools.getProductFactById(String.valueOf(standard));
        tools.searchOnlineProducts("手工陶瓷马克杯曜石黑和月影白", 5);
        tools.retrieveMerchantKnowledge("定制、支付、售后、快递", 5);
        tools.listLogisticsCarriers();
        assertEquals(before, businessSnapshot());
    }

    private void assertFirstCategory(String question, PolicyCategory expected) {
        List<PolicyFact> facts = tools.retrieveMerchantKnowledge(question, 5);
        assertFalse(facts.isEmpty(), question);
        assertEquals(expected, facts.get(0).category(), question);
        assertFalse(facts.stream().anyMatch(f -> f.title().contains("草稿") || f.content().contains("一折")));
    }

    private Map<String, Object> businessSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        for (String table : List.of("product", "shop_order", "order_item", "cart_item", "after_sale_application")) {
            snapshot.put(table + "_count", jdbc.queryForObject("select count(*) from " + table, Integer.class));
        }
        snapshot.put("product_state", jdbc.queryForList(
                "select id, price, stock, status, offline_reason from product order by id"));
        return snapshot;
    }
}
