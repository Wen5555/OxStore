package com.team.shop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.domain.BusinessTime;
import com.team.shop.domain.OrderStatus;
import com.team.shop.entity.Category;
import com.team.shop.entity.Customer;
import com.team.shop.entity.OrderDeliveryAddress;
import com.team.shop.entity.OrderItem;
import com.team.shop.entity.Product;
import com.team.shop.entity.ShopOrder;
import com.team.shop.repository.AfterSaleApplicationRepository;
import com.team.shop.repository.AfterSaleAttachmentRepository;
import com.team.shop.repository.CategoryRepository;
import com.team.shop.repository.CustomerAddressRepository;
import com.team.shop.repository.CustomerRepository;
import com.team.shop.repository.LogisticsCarrierRepository;
import com.team.shop.repository.OrderLogisticsRepository;
import com.team.shop.repository.ProductRepository;
import com.team.shop.repository.RefundRecordRepository;
import com.team.shop.repository.ShopOrderRepository;
import com.team.shop.security.JwtUtil;
import com.team.shop.service.LogisticsSimulator;
import com.team.shop.service.AfterSaleAttachmentStorage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

@SpringBootTest(properties = {
        "shop.jwt.secret=challenge-c-r4-secret-0123456789abcdef",
        "shop.admin.initial-password=ChallengeC-Password8",
        "shop.challenge-c.jobs.initial-delay-ms=3600000",
        "shop.challenge-c.logistics-simulator.initial-delay-ms=3600000",
        "shop.after-sale.cleanup.initial-delay-ms=3600000",
        "payment.require-https=false"
})
@AutoConfigureMockMvc
class ChallengeCR4IntegrationTest {
    private static final Path UPLOAD_DIRECTORY = Path.of(
            System.getProperty("java.io.tmpdir"),
            "oxstore-r4-" + UUID.randomUUID());

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url",
                () -> "jdbc:h2:mem:cr4;MODE=MySQL;DB_CLOSE_DELAY=-1");
        properties.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        properties.add("spring.datasource.username", () -> "sa");
        properties.add("spring.datasource.password", () -> "");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        properties.add("shop.upload-dir", UPLOAD_DIRECTORY::toString);
    }

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtUtil jwt;
    @Autowired private TransactionTemplate transactions;
    @Autowired private CustomerRepository customers;
    @Autowired private CategoryRepository categories;
    @Autowired private ProductRepository products;
    @Autowired private ShopOrderRepository orders;
    @Autowired private CustomerAddressRepository addresses;
    @Autowired private AfterSaleApplicationRepository afterSales;
    @Autowired private AfterSaleAttachmentRepository attachments;
    @Autowired private RefundRecordRepository refunds;
    @Autowired private LogisticsCarrierRepository carriers;
    @Autowired private OrderLogisticsRepository logistics;
    @Autowired private LogisticsSimulator simulator;
    @Autowired private JdbcTemplate jdbc;
    @org.springframework.boot.test.mock.mockito.MockBean private Clock clock;

    @BeforeEach
    void setClock() {
        when(clock.getZone()).thenReturn(ZoneId.of("Asia/Shanghai"));
        when(clock.instant()).thenAnswer(invocation -> Instant.now());
    }

    @AfterAll
    static void cleanUploadDirectory() throws IOException {
        FileSystemUtils.deleteRecursively(UPLOAD_DIRECTORY);
    }

    @Test
    void addressDefaultsArePerCustomerAndForeignAddressesAreForbidden() throws Exception {
        Fixture fixture = fixture(OrderStatus.SHIPPED);
        String customerToken = token(fixture.customer());

        JsonNode first = perform(postJson("/api/me/addresses", Map.of(
                "recipient", "收件人",
                "phone", "123",
                "detail", "地址一"), customerToken), 201).path("data");
        assertTrue(first.path("isDefault").asBoolean());

        JsonNode second = perform(postJson("/api/me/addresses", Map.of(
                "recipient", "收件人二",
                "phone", "456",
                "detail", "地址二",
                "isDefault", true), customerToken), 201).path("data");
        assertTrue(second.path("isDefault").asBoolean());
        assertFalse(addresses.findById(Long.valueOf(first.path("addressId").asText()))
                .orElseThrow().isDefaultAddress());

        JsonNode updated = perform(putJson(
                "/api/me/addresses/" + first.path("addressId").asText(),
                Map.of("recipient", "更新收件人", "phone", "789", "detail", "更新地址"),
                customerToken), 200).path("data");
        assertEquals("更新收件人", updated.path("recipient").asText());

        String otherToken = token(createCustomer());
        JsonNode forbidden = perform(putJson(
                "/api/me/addresses/" + second.path("addressId").asText(),
                Map.of("recipient", "篡改", "phone", "1", "detail", "无权"),
                otherToken), 403);
        assertEquals(40302, forbidden.path("code").asInt());

        perform(delete("/api/me/addresses/" + second.path("addressId").asText())
                .secure(true)
                .header("Authorization", "Bearer " + customerToken), 200);
        assertEquals(1, addresses.findByCustomerIdOrderByIdAsc(fixture.customer().getId()).size());
        assertFalse(addresses.findByCustomerIdOrderByIdAsc(fixture.customer().getId()).get(0).isDefaultAddress());
    }

    @Test
    void concurrentAddressCreationAndDefaultChangesKeepExactlyOneDefault() throws Exception {
        Customer customer = createCustomer();
        String customerToken = token(customer);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<HttpResult> firstCreate = executor.submit(() -> concurrentRequest(
                    ready, start, postJson("/api/me/addresses", Map.of(
                            "recipient", "并发地址一", "phone", "101", "detail", "地址一"), customerToken)));
            Future<HttpResult> secondCreate = executor.submit(() -> concurrentRequest(
                    ready, start, postJson("/api/me/addresses", Map.of(
                            "recipient", "并发地址二", "phone", "102", "detail", "地址二"), customerToken)));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            JsonNode first = responseData(firstCreate.get(10, TimeUnit.SECONDS), 201);
            JsonNode second = responseData(secondCreate.get(10, TimeUnit.SECONDS), 201);
            String firstId = first.path("addressId").asText();
            String secondId = second.path("addressId").asText();
            assertTrue(first.path("isDefault").asBoolean() ^ second.path("isDefault").asBoolean());

            CountDownLatch defaultReady = new CountDownLatch(2);
            CountDownLatch defaultStart = new CountDownLatch(1);
            Future<HttpResult> setFirstDefault = executor.submit(() -> concurrentRequest(
                    defaultReady, defaultStart, put("/api/me/addresses/" + firstId + "/default")
                            .secure(true).header("Authorization", "Bearer " + customerToken)));
            Future<HttpResult> setSecondDefault = executor.submit(() -> concurrentRequest(
                    defaultReady, defaultStart, put("/api/me/addresses/" + secondId + "/default")
                            .secure(true).header("Authorization", "Bearer " + customerToken)));
            assertTrue(defaultReady.await(5, TimeUnit.SECONDS));
            defaultStart.countDown();
            assertEquals(200, setFirstDefault.get(10, TimeUnit.SECONDS).status());
            assertEquals(200, setSecondDefault.get(10, TimeUnit.SECONDS).status());

            List<com.team.shop.entity.CustomerAddress> stored =
                    addresses.findByCustomerIdOrderByIdAsc(customer.getId());
            assertEquals(2, stored.size());
            assertEquals(1, stored.stream().filter(com.team.shop.entity.CustomerAddress::isDefaultAddress).count());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void attachmentsAfterSaleIdempotencyQueriesAndResultAreConsistent() throws Exception {
        Fixture fixture = fixture(OrderStatus.SHIPPED);
        String customerToken = token(fixture.customer());
        byte[] content = new byte[5 * 1024 * 1024 + 1];
        content[0] = '<';
        MockMultipartFile file = new MockMultipartFile(
                "file", "evidence.html", "text/html", content);
        JsonNode uploaded = perform(multipart("/api/me/after-sale-attachments")
                .file(file)
                .secure(true)
                .header("Authorization", "Bearer " + customerToken), 201).path("data");
        String attachmentId = uploaded.path("attachmentId").asText();
        assertEquals("evidence.html", uploaded.path("originalName").asText());

        String requestKey = UUID.randomUUID().toString();
        Map<String, Object> input = Map.of(
                "quantity", "2",
                "title", "商品存在问题",
                "description", "请协助处理",
                "attachmentIds", List.of(attachmentId));
        String path = "/api/me/orders/" + fixture.order().getId()
                + "/items/" + fixture.orderItem().getId() + "/after-sales";
        JsonNode created = perform(postJson(path, input, customerToken)
                .header("Idempotency-Key", requestKey), 201).path("data");
        String afterSaleId = created.path("afterSaleId").asText();
        assertEquals("PENDING", created.path("status").asText());
        assertEquals(1, created.path("images").size());
        assertTrue(attachments.findById(Long.valueOf(attachmentId)).orElseThrow().isBound());

        JsonNode replay = perform(postJson(path, input, customerToken)
                .header("Idempotency-Key", requestKey), 201).path("data");
        assertEquals(afterSaleId, replay.path("afterSaleId").asText());

        JsonNode changedReplay = perform(postJson(path, Map.of(
                "quantity", "1", "title", "改动"), customerToken)
                .header("Idempotency-Key", requestKey), 409);
        assertEquals(41013, changedReplay.path("code").asInt());

        JsonNode duplicateItem = perform(postJson(path, input, customerToken)
                .header("Idempotency-Key", UUID.randomUUID().toString()), 409);
        assertEquals(41010, duplicateItem.path("code").asInt());

        JsonNode order = perform(get("/api/me/orders/" + fixture.order().getId())
                .secure(true)
                .header("Authorization", "Bearer " + customerToken), 200).path("data");
        assertTrue(order.path("hasAfterSale").asBoolean());
        assertEquals(afterSaleId, order.path("items").get(0).path("afterSaleId").asText());
        assertEquals("PAID", order.path("payment").path("status").asText());

        String sellerToken = sellerToken();
        JsonNode list = perform(get("/api/admin/after-sales?page=1&size=10")
                .secure(true)
                .header("Authorization", "Bearer " + sellerToken), 200).path("data");
        JsonNode listed = findById(list.path("items"), afterSaleId);
        assertEquals(fixture.order().getOrderNo(), listed.path("orderNo").asText());
        assertEquals(fixture.customer().getUsername(), listed.path("customerName").asText());
        assertEquals("售后商品", listed.path("productName").asText());
        assertEquals("2", listed.path("quantity").asText());
        assertEquals("商品存在问题", listed.path("title").asText());

        JsonNode foreignDetail = perform(get("/api/me/after-sales/" + afterSaleId)
                .secure(true)
                .header("Authorization", "Bearer " + token(createCustomer())), 403);
        assertEquals(40302, foreignDetail.path("code").asInt());

        var sellerFile = mvc.perform(get("/api/after-sale-attachments/" + attachmentId + "/content")
                        .secure(true)
                        .header("Authorization", "Bearer " + sellerToken))
                .andReturn()
                .getResponse();
        assertEquals(200, sellerFile.getStatus());
        assertTrue(sellerFile.getContentAsByteArray().length > 5 * 1024 * 1024);
        assertTrue(sellerFile.getHeader("Content-Disposition").contains("attachment"));

        var foreignFile = mvc.perform(get("/api/after-sale-attachments/" + attachmentId + "/content")
                        .secure(true)
                        .header("Authorization", "Bearer " + token(createCustomer())))
                .andReturn()
                .getResponse();
        assertEquals(403, foreignFile.getStatus());

        JsonNode result = perform(postJson(
                "/api/admin/after-sales/" + afterSaleId + "/result",
                Map.of("result", "RETURN_REFUND"),
                sellerToken), 200).path("data");
        assertEquals("PROCESSED", result.path("status").asText());
        assertEquals("24.60", result.path("refund").path("amount").asText());
        assertEquals(new BigInteger("9"), products.findById(fixture.product().getId()).orElseThrow().getStock());
        assertEquals(OrderStatus.SHIPPED, orders.findById(fixture.order().getId()).orElseThrow().getStatus());
        assertEquals(new BigDecimal("24.60"), refunds.findByOrderIdOrderByIdAsc(fixture.order().getId())
                .get(0).getAmount());

        JsonNode repeatedResult = perform(postJson(
                "/api/admin/after-sales/" + afterSaleId + "/result",
                Map.of("unexpected", "field"),
                sellerToken), 409);
        assertEquals(41012, repeatedResult.path("code").asInt());
    }

    @Test
    void attachmentFailureLeavesNoApplicationAndStoredFileSurvivesStorageRecreation() throws Exception {
        Fixture fixture = fixture(OrderStatus.SHIPPED);
        String customerToken = token(fixture.customer());
        long attachmentCountBefore = attachments.count();
        long afterSaleCountBefore = afterSales.count();

        perform(multipart("/api/me/after-sale-attachments")
                .file(new MockMultipartFile("file", "empty.txt", "text/plain", new byte[0]))
                .secure(true)
                .header("Authorization", "Bearer " + customerToken), 400);
        assertEquals(attachmentCountBefore, attachments.count());
        assertEquals(afterSaleCountBefore, afterSales.count());

        byte[] content = "persisted attachment".getBytes(StandardCharsets.UTF_8);
        JsonNode uploaded = perform(multipart("/api/me/after-sale-attachments")
                .file(new MockMultipartFile("file", "evidence.bin", "application/octet-stream", content))
                .secure(true)
                .header("Authorization", "Bearer " + customerToken), 201).path("data");
        var metadata = attachments.findById(Long.valueOf(uploaded.path("attachmentId").asText())).orElseThrow();
        AfterSaleAttachmentStorage restartedStorage = new AfterSaleAttachmentStorage(UPLOAD_DIRECTORY.toString());
        assertArrayEquals(content, Files.readAllBytes(restartedStorage.resolve(metadata.getStorageKey())));

        JsonNode rejected = perform(postJson(
                "/api/me/orders/" + fixture.order().getId()
                        + "/items/" + fixture.orderItem().getId() + "/after-sales",
                Map.of("quantity", "1", "title", "不可创建空申请", "attachmentIds", List.of("999999999999")),
                customerToken).header("Idempotency-Key", UUID.randomUUID().toString()), 404);
        assertEquals(40406, rejected.path("code").asInt());
        assertTrue(afterSales.findByOrderIdIn(List.of(fixture.order().getId())).isEmpty());
        assertFalse(attachments.findById(metadata.getId()).orElseThrow().isBound());
    }

    @Test
    void sellerCancellationAndAfterSaleSubmissionSerializeOnTheSameOrder() throws Exception {
        Fixture fixture = fixture(OrderStatus.SHIPPED);
        String customerToken = token(fixture.customer());
        String sellerToken = sellerToken();
        String afterSalePath = "/api/me/orders/" + fixture.order().getId()
                + "/items/" + fixture.orderItem().getId() + "/after-sales";
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<HttpResult> afterSale = executor.submit(() -> concurrentRequest(
                    ready,
                    start,
                    postJson(afterSalePath, Map.of(
                            "quantity", "1",
                            "title", "竞争售后申请",
                            "attachmentIds", List.of()), customerToken)
                            .header("Idempotency-Key", UUID.randomUUID().toString())));
            Future<HttpResult> cancellation = executor.submit(() -> concurrentRequest(
                    ready,
                    start,
                    postJson("/api/admin/orders/" + fixture.order().getId() + "/cancel",
                            Map.of("expectedStatus", "SHIPPED", "reason", "竞争取消"),
                            sellerToken)));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            HttpResult afterSaleResult = afterSale.get(15, TimeUnit.SECONDS);
            HttpResult cancellationResult = cancellation.get(15, TimeUnit.SECONDS);
            boolean afterSaleWon = afterSaleResult.status() == 201;
            boolean cancellationWon = cancellationResult.status() == 200;
            assertTrue(afterSaleWon ^ cancellationWon,
                    "Exactly one operation must commit: after-sale=" + afterSaleResult
                            + ", cancellation=" + cancellationResult);

            if (afterSaleWon) {
                assertEquals(409, cancellationResult.status());
                assertEquals(41006, json.readTree(cancellationResult.body()).path("code").asInt());
                assertTrue(afterSales.findByOrderIdIn(List.of(fixture.order().getId())).size() == 1);
                assertEquals(OrderStatus.SHIPPED, orders.findById(fixture.order().getId()).orElseThrow().getStatus());
            } else {
                assertEquals(409, afterSaleResult.status());
                assertEquals(40911, json.readTree(afterSaleResult.body()).path("code").asInt());
                assertTrue(afterSales.findByOrderIdIn(List.of(fixture.order().getId())).isEmpty());
                assertEquals(OrderStatus.CANCELLED, orders.findById(fixture.order().getId()).orElseThrow().getStatus());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shippingTrackingCorrectionAndLogisticsSimulationUseOrderLifecycle() throws Exception {
        Fixture fixture = fixture(OrderStatus.PREPARED);
        jdbc.update("insert into logistics_carrier (code, name, sort_order) values (?, ?, ?)",
                "SF", "顺丰", 1);
        assertNotNull(carriers.findById("SF").orElse(null));

        JsonNode shipped = perform(postJson(
                "/api/admin/orders/" + fixture.order().getId() + "/actions",
                Map.of(
                        "action", "SHIP",
                        "expectedStatus", "PREPARED",
                        "carrierCode", "SF",
                        "trackingNo", "TRACK-001"),
                sellerToken()), 200).path("data");
        assertEquals("TRACK-001", shipped.path("logistics").path("trackingNo").asText());
        assertEquals("SHIPPED", shipped.path("status").asText());

        JsonNode correction = perform(putJson(
                "/api/admin/orders/" + fixture.order().getId() + "/tracking-number",
                Map.of("trackingNo", "TRACK-002"),
                sellerToken()), 200).path("data");
        assertEquals("TRACK-002", correction.path("trackingNo").asText());

        for (int step = 0; step < 4; step++) {
            simulator.tick();
        }
        assertEquals("DELIVERED", logistics.findByOrderIdWithCarrier(fixture.order().getId())
                .orElseThrow().getStatus().name());

        JsonNode detail = perform(get("/api/admin/orders/" + fixture.order().getId())
                .secure(true)
                .header("Authorization", "Bearer " + sellerToken()), 200).path("data");
        assertEquals("TRACK-002", detail.path("logistics").path("trackingNo").asText());
        assertEquals("DELIVERED", detail.path("logistics").path("status").asText());

        JsonNode buyerLogistics = perform(get("/api/me/orders/" + fixture.order().getId() + "/logistics")
                .secure(true)
                .header("Authorization", "Bearer " + token(fixture.customer())), 200);
        assertEquals("DELIVERED", buyerLogistics.path("data").path("status").asText());

        JsonNode buyerDenied = perform(get("/api/me/orders/" + fixture.order().getId() + "/logistics")
                .secure(true)
                .header("Authorization", "Bearer " + token(createCustomer())), 403);
        assertEquals(40302, buyerDenied.path("code").asInt());
    }

    private Fixture fixture(OrderStatus finalStatus) {
        return transactions.execute(status -> {
            var now = BusinessTime.now();
            Customer customer = customers.saveAndFlush(new Customer(
                    "r4-" + UUID.randomUUID(), "hash", "123", null, now));
            Category category = categories.saveAndFlush(new Category("r4-category", null));
            Product product = products.saveAndFlush(Product.create(
                    "售后商品", "", new BigDecimal("12.30"), 10, category));
            ShopOrder order = ShopOrder.createChallengeC(
                    UUID.randomUUID().toString(),
                    customer,
                    new BigDecimal("36.90"),
                    now,
                    new OrderDeliveryAddress("收货人", "123", "地区", "详细地址"));
            OrderItem orderItem = order.addItem(
                    product,
                    product.getName(),
                    new BigDecimal("12.30"),
                    new BigInteger("3"),
                    new BigDecimal("36.90"));
            order.applyStatus(OrderStatus.PENDING_PAYMENT);
            order.recordPaidAt(now);
            order.applyStatus(OrderStatus.PAID);
            order.applyStatus(OrderStatus.CONFIRMED);
            order.applyStatus(OrderStatus.PREPARED);
            if (finalStatus == OrderStatus.SHIPPED || finalStatus == OrderStatus.COMPLETED) {
                order.applyStatus(OrderStatus.SHIPPED);
            }
            if (finalStatus == OrderStatus.COMPLETED) {
                order.applyStatus(OrderStatus.COMPLETED);
            }
            product.deductForOrder(new BigInteger("3"), now);
            orders.saveAndFlush(order);
            return new Fixture(customer, product, order, orderItem);
        });
    }

    private Customer createCustomer() {
        return transactions.execute(status -> customers.saveAndFlush(new Customer(
                "r4-" + UUID.randomUUID(), "hash", "123", null, BusinessTime.now())));
    }

    private String token(Customer customer) {
        return jwt.generate(customer.getId(), "CUSTOMER", customer.getUsername());
    }

    private String sellerToken() {
        return jwt.generate(1L, "SELLER", "admin");
    }

    private MockHttpServletRequestBuilder postJson(String path, Object body, String token) throws Exception {
        return post(path)
                .secure(true)
                .contentType("application/json")
                .content(json.writeValueAsBytes(body))
                .header("Authorization", "Bearer " + token);
    }

    private MockHttpServletRequestBuilder putJson(String path, Object body, String token) throws Exception {
        return put(path)
                .secure(true)
                .contentType("application/json")
                .content(json.writeValueAsBytes(body))
                .header("Authorization", "Bearer " + token);
    }

    private JsonNode perform(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
        HttpResult response = performRaw(request);
        assertEquals(expectedStatus, response.status(), response.body());
        return response.body().isBlank() ? json.createObjectNode() : json.readTree(response.body());
    }

    private HttpResult concurrentRequest(
            CountDownLatch ready,
            CountDownLatch start,
            MockHttpServletRequestBuilder request) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent test did not receive its start signal");
        }
        return performRaw(request);
    }

    private HttpResult performRaw(MockHttpServletRequestBuilder request) throws Exception {
        var response = mvc.perform(request).andReturn().getResponse();
        return new HttpResult(response.getStatus(), response.getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode responseData(HttpResult response, int expectedStatus) throws Exception {
        assertEquals(expectedStatus, response.status(), response.body());
        return json.readTree(response.body()).path("data");
    }

    private JsonNode findById(JsonNode values, String afterSaleId) {
        for (JsonNode value : values) {
            if (afterSaleId.equals(value.path("afterSaleId").asText())) {
                return value;
            }
        }
        throw new AssertionError("After-sale not present in the seller list: " + afterSaleId);
    }

    private record Fixture(Customer customer, Product product, ShopOrder order, OrderItem orderItem) {
    }

    private record HttpResult(int status, String body) {
    }
}
