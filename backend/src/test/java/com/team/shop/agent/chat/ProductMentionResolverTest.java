package com.team.shop.agent.chat;

import com.team.shop.agent.tools.ProductFact;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProductMentionResolverTest {
    private final ProductMentionResolver resolver = new ProductMentionResolver();

    private static ProductFact fact(long id, String name, long price, long stock, boolean available,
                                    boolean custom, Map<String, String> attrs) {
        return new ProductFact(String.valueOf(id), "SKU-" + id, "SPU", name, price, BigInteger.valueOf(stock),
                "日用", "", attrs, custom, true, true, available, "2026-12-23T10:00:00Z");
    }

    private final ProductFact std = fact(1, "AG048-标准保温杯-足库存10", 1250, 10, true, false,
            Map.of("material", "316不锈钢", "capacity", "500ml", "color", "银色"));
    private final ProductFact black = fact(2, "AG048-手工陶瓷马克杯-曜石黑350ml", 5990, 8, true, false,
            Map.of("color", "曜石黑", "capacity", "350ml", "craft", "手工拉坯哑光釉"));
    private final ProductFact white = fact(3, "AG048-手工陶瓷马克杯-月影白450ml", 6990, 6, true, false,
            Map.of("color", "月影白", "capacity", "450ml", "craft", "手工拉坯亮面釉"));
    private final ProductFact zero = fact(4, "AG048-零库存自动下架商品", 1990, 0, false, false, Map.of());
    private final ProductFact custom = fact(5, "AG048-专属激光刻字钢笔礼盒（自由定制）", 19900, 8, true, true,
            Map.of("customization", "支持激光刻字（限12字），需回 Web 端下单"));
    private final List<ProductFact> all = List.of(std, black, white, custom);

    @Test
    void contextProductIsIncludedWhenItIsAvailableEvenIfAnswerDoesNotRepeatItsName() {
        assertEquals(List.of("1"), resolver.resolve("现有资料未提供杯盖耐热温度，不会编造。", List.of(std), "1"));
        assertEquals(List.of("5"), resolver.resolve("刻字限12个中文字符，需回 Web 端下单。", List.of(custom), "5"));
    }

    @Test
    void unavailableContextProductAndUnknownIdsNeverAppearInProducts() {
        assertTrue(resolver.resolve("当前无货或已下架，暂不可售。", List.of(zero), "4").isEmpty());
        assertTrue(resolver.resolve("没有这款商品", List.of(std), "999").isEmpty());
        assertTrue(resolver.resolve("答案", List.of(), null).isEmpty());
    }

    @Test
    void searchResultsAreFilteredToProductsActuallyMentionedInTheAnswer() {
        assertEquals(List.of("2", "3"), resolver.resolve(
                "曜石黑款售价59.90元、350ml、哑光釉；月影白款售价69.90元、450ml、亮面釉。",
                List.of(std, black, white, custom), null));
        assertEquals(List.of("1", "2", "3"), resolver.resolve(
                "标准保温杯12.50元500ml；手工陶瓷马克杯曜石黑款59.90元350ml；月影白款69.90元450ml。",
                all, null));
        assertEquals(List.of("5"), resolver.resolve("激光刻字钢笔礼盒需回 Web 端下单。", all, null));
        assertTrue(resolver.resolve("暂无在售商品与公开政策资料。", all, null).isEmpty());
        assertTrue(resolver.resolve("固态硬盘没有相关在售商品。", all, null).isEmpty());
    }
}
