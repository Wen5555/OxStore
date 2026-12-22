package com.team.shop.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.team.shop.agent.cart.AgentCartService;
import com.team.shop.domain.BusinessTime;
import com.team.shop.entity.*;
import com.team.shop.repository.AgentCartItemRepository;
import com.team.shop.repository.AgentCartRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:agent_cart_api;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=15000",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop", "shop.jwt.secret=7f8c1a204b6d4590a31879cde052bf64",
        "shop.admin.initial-password=Test-Pass-9931!", "agent.merchant-api-key=cart-test-key",
        "agent.merchant-id=cart-test-merchant", "agent.public-base-url=https://shop.example.com"})
@AutoConfigureMockMvc
class AgentCartIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    @Autowired AgentCartService service;
    @Autowired AgentCartRepository cartRows;
    @SpyBean AgentCartItemRepository items;
    long first, second, custom, auction;

    @BeforeEach void seed() {
        long[] ids = tx.execute(s -> {
            Category category = new Category("cart-" + UUID.randomUUID(), null); em.persist(category);
            Product a = Product.create("商品A", "描述", new BigDecimal("12.34"), new BigInteger("999999999999999999999999999999"), category);
            Product b = Product.create("商品B", "描述", new BigDecimal("5.00"), 2, category);
            Product c = Product.create("定制", "描述", new BigDecimal("1.00"), 5, category);
            c.assignCatalog("SKU-" + UUID.randomUUID(), "SPU", Map.of(), true);
            Product d = Product.createAuction("拍卖", "描述", new BigDecimal("1.00"), category);
            em.persist(a); em.persist(b); em.persist(c); em.persist(d); em.flush();
            return new long[]{a.getId(),b.getId(),c.getId(),d.getId()};
        });
        first=ids[0]; second=ids[1]; custom=ids[2]; auction=ids[3];
    }

    private String lines(long id, String quantity) { return "{\"line_items\":[{\"id\":\""+id+"\",\"quantity\":"+quantity+"}]}"; }
    private MvcResult call(String method, String path, String body, String key) throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(method), path)
                .header("Authorization", "Bearer cart-test-key").header("API-Version", "2026-11-19");
        if (key != null) request.header("Idempotency-Key",key);
        if (body != null) request.contentType("application/json").content(body);
        return mvc.perform(request).andReturn();
    }
    private JsonNode body(MvcResult r) throws Exception { return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8)); }
    private String create() throws Exception {
        MvcResult r=call("POST","/carts",lines(first,"2"),UUID.randomUUID().toString());
        assertEquals(201,r.getResponse().getStatus(),r.getResponse().getContentAsString()); return body(r).get("id").asText();
    }
    private int count(String table) { return db.queryForObject("select count(*) from " + table,Integer.class); }

    @Test void lifecycleEstimatesClearExpiryAndCancelReplay() throws Exception {
        String id=create();
        JsonNode original=body(call("GET","/carts/"+id,null,null));
        assertEquals(2468,original.path("totals").get(1).get("amount").asInt());
        assertEquals(1234,original.path("line_items").get(0).path("item").path("unit_amount").asInt());
        assertEquals("https://shop.example.com/cart/"+id,original.path("continue_url").asText());
        assertEquals(0,original.path("buyer").size());
        db.update("update agent_cart set expires_at=? where public_id=?",BusinessTime.now().plusHours(1),id);
        assertEquals(200,call("PUT","/carts/"+id,lines(second,"1"),null).getResponse().getStatus());
        var expiry=db.queryForObject("select expires_at from agent_cart where public_id=?",LocalDateTime.class,id);
        assertTrue(expiry.isAfter(BusinessTime.now().plusHours(23)));
        assertEquals(200,call("PUT","/carts/"+id,"{\"line_items\":[]}",null).getResponse().getStatus());
        JsonNode empty=body(call("GET","/carts/"+id,null,null)); assertTrue(empty.path("line_items").isEmpty());
        assertEquals(0,empty.path("totals").get(1).get("amount").asInt());
        String key=UUID.randomUUID().toString();
        MvcResult canceled=call("POST","/carts/"+id+"/cancel",null,key); assertEquals(200,canceled.getResponse().getStatus());
        var replay=call("POST","/carts/"+id+"/cancel",null,key);
        assertEquals(body(canceled),body(replay)); assertEquals("true",replay.getResponse().getHeader("Idempotent-Replayed"));
        for(String method:List.of("GET","PUT","POST")) {
            var r=call(method,"/carts/"+id+(method.equals("POST")?"/cancel":""),method.equals("PUT")?lines(first,"1"):null,UUID.randomUUID().toString());
            assertEquals(404,r.getResponse().getStatus()); assertEquals("CART_NOT_FOUND",body(r).path("code").asText());
        }
    }

    @Test void readsLivePricesAndCancelsWithFinalSnapshotWithoutStockOrOrders() throws Exception {
        String stock=db.queryForObject("select stock from product where id=?",String.class,first);
        int orders=count("shop_order"), payments=count("payment_attempt"), webCart=count("cart_item");
        String id=create(); db.update("update product set price=20.00 where id=?",first);
        JsonNode current=body(call("GET","/carts/"+id,null,null));
        assertEquals(4000,current.path("totals").get(1).path("amount").asInt());
        assertEquals(current,body(call("POST","/carts/"+id+"/cancel",null,UUID.randomUUID().toString())));
        assertEquals(2000L,db.queryForObject("select unit_price_cents from agent_cart_item where cart_id=(select id from agent_cart where public_id=?)",Long.class,id));
        assertEquals(stock,db.queryForObject("select stock from product where id=?",String.class,first));
        assertEquals(orders,count("shop_order")); assertEquals(payments,count("payment_attempt")); assertEquals(webCart,count("cart_item"));
    }

    @Test void badRequestsKeepWholeCartAndBuyerUnchanged() throws Exception {
        String id=create(); JsonNode before=body(call("GET","/carts/"+id,null,null));
        for(String bad:List.of("{}","{", "{\"line_items\":null}",lines(first,"0"),lines(first,"-1"),lines(first,"1.5"),lines(first,"\"2\""),
                "{\"line_items\":[{\"id\":\""+first+"\",\"quantity\":1,\"text\":\"刻字\"}]}",
                "{\"line_items\":[{\"id\":\""+first+"\",\"quantity\":1},{\"id\":"+first+",\"quantity\":2}]}",
                lines(first,"1").replace("}]}","}],\"buyer\":{\"phone\":123}}"))) {
            assertEquals(400,call("PUT","/carts/"+id,bad,null).getResponse().getStatus(),bad);
            assertEquals(before,body(call("GET","/carts/"+id,null,null)));
        }
        int carts=count("agent_cart");
        assertEquals(400,call("POST","/carts","{\"line_items\":[]}",UUID.randomUUID().toString()).getResponse().getStatus());
        assertEquals(carts,count("agent_cart"));
    }

    @Test void secondLineFailureAndInvalidProductsReturnProtocolErrors() throws Exception {
        String id=create();
        for(long product:List.of(custom,auction,Long.MAX_VALUE,second)) {
            String request="{\"line_items\":[{\"id\":\""+first+"\",\"quantity\":1},{\"id\":\""+product+"\",\"quantity\":3}]}";
            var result=call("PUT","/carts/"+id,request,null);
            assertEquals(product==custom?400:product==Long.MAX_VALUE?404:409,result.getResponse().getStatus());
            assertTrue(body(result).path("param").asText().startsWith("$.line_items[1]"));
            assertEquals(String.valueOf(first),body(call("GET","/carts/"+id,null,null)).path("line_items").get(0).path("item").path("id").asText());
        }
    }

    @Test void expirationAndMerchantIsolation() throws Exception {
        String id=create();
        AgentProtocolException ex=assertThrows(AgentProtocolException.class,()->service.get("another-merchant",id)); assertEquals(404,ex.getStatus());
        db.update("update agent_cart set expires_at=? where public_id=?",BusinessTime.now().minusSeconds(1),id);
        assertEquals(404,call("GET","/carts/"+id,null,null).getResponse().getStatus());
        assertEquals(404,call("PUT","/carts/"+id,lines(first,"1"),null).getResponse().getStatus());
        assertEquals(404,call("POST","/carts/"+id+"/cancel",null,UUID.randomUUID().toString()).getResponse().getStatus());
    }

    @Test void hugeAmountsAreExactAndBuyerIsOptionalRetainedOrReplaced() throws Exception {
        String huge="123456789012345678901234";
        String request=lines(first,huge).replace("}]}","}],\"buyer\":{\"email\":\"demo@example.com\"}}");
        var r=call("POST","/carts",request,UUID.randomUUID().toString()); assertEquals(201,r.getResponse().getStatus());
        JsonNode cart=body(r); String id=cart.get("id").asText();
        assertEquals(new BigInteger(huge).multiply(BigInteger.valueOf(1234)),cart.path("totals").get(1).path("amount").bigIntegerValue());
        assertEquals(cart.path("buyer"),body(call("PUT","/carts/"+id,lines(first,"1"),null)).path("buyer"));
        assertTrue(body(call("PUT","/carts/"+id,"{\"line_items\":[],\"buyer\":{}}",null)).path("buyer").isEmpty());
    }

    @Test void identicalAndConflictingCreateReplays() throws Exception {
        String key=UUID.randomUUID().toString(), request=lines(first,"1"); int before=count("agent_cart");
        var initial=call("POST","/carts",request,key); var replay=call("POST","/carts",request,key);
        assertEquals(201,initial.getResponse().getStatus()); assertEquals(body(initial),body(replay));
        assertEquals("true",replay.getResponse().getHeader("Idempotent-Replayed"));
        assertEquals(400,call("POST","/carts",lines(first,"2"),key).getResponse().getStatus()); assertEquals(before+1,count("agent_cart"));
    }

    @Test void failureAfterDeletingOldLinesRollsBackAndSamePostKeyCanRetry() throws Exception {
        String id=create(); JsonNode before=body(call("GET","/carts/"+id,null,null));
        doThrow(new IllegalStateException("injected cart item write failure")).when(items).save(any(AgentCartItem.class));
        try { assertEquals(500,call("PUT","/carts/"+id,lines(second,"1"),null).getResponse().getStatus()); }
        finally { reset(items); }
        assertEquals(before,body(call("GET","/carts/"+id,null,null)));
        String key=UUID.randomUUID().toString();
        assertEquals(409,call("POST","/carts",lines(second,"3"),key).getResponse().getStatus());
        assertEquals(201,call("POST","/carts",lines(second,"1"),key).getResponse().getStatus());
    }

    @Test void tenConcurrentCreatesWithSameKeyProduceOneCartAndReplay() throws Exception {
        String key=UUID.randomUUID().toString(), request=lines(first,"1"); int before=count("agent_cart");
        ExecutorService pool=Executors.newFixedThreadPool(10); CountDownLatch start=new CountDownLatch(1);
        try {
            List<Future<MvcResult>> results=new ArrayList<>();
            for(int i=0;i<10;i++) results.add(pool.submit(()->{ start.await(); return call("POST","/carts",request,key); }));
            start.countDown(); Set<JsonNode> bodies=new HashSet<>(); int replay=0;
            for(var future:results) { var r=future.get(30,TimeUnit.SECONDS); assertEquals(201,r.getResponse().getStatus()); bodies.add(body(r)); if("true".equals(r.getResponse().getHeader("Idempotent-Replayed"))) replay++; }
            assertEquals(1,bodies.size()); assertEquals(9,replay); assertEquals(before+1,count("agent_cart"));
        } finally { pool.shutdownNow(); }
    }

    @Test void concurrentReplacementAndCancellationKeepOneWholeSnapshot() throws Exception {
        String id=create();
        ExecutorService pool=Executors.newFixedThreadPool(6);
        try {
            CountDownLatch start=new CountDownLatch(1);
            List<Future<MvcResult>> updates=new ArrayList<>();
            for(int i=0;i<6;i++) {
                long product=i%2==0?first:second;
                updates.add(pool.submit(()->{start.await(); return call("PUT","/carts/"+id,lines(product,"1"),null);}));
            }
            start.countDown();
            for(var update:updates) {
                var r=update.get(30,TimeUnit.SECONDS);
                assertEquals(200,r.getResponse().getStatus());
                assertEquals(1,body(r).path("line_items").size());
            }
            JsonNode finalCart=body(call("GET","/carts/"+id,null,null));
            CountDownLatch cancelStart=new CountDownLatch(1);
            List<Future<MvcResult>> cancellations=new ArrayList<>();
            for(int i=0;i<6;i++) cancellations.add(pool.submit(()->{
                cancelStart.await(); return call("POST","/carts/"+id+"/cancel",null,UUID.randomUUID().toString());
            }));
            cancelStart.countDown(); int canceled=0;
            for(var future:cancellations) {
                var r=future.get(30,TimeUnit.SECONDS);
                if(r.getResponse().getStatus()==200) { canceled++; assertEquals(finalCart,body(r)); }
                else { assertEquals(404,r.getResponse().getStatus()); assertEquals("CART_NOT_FOUND",body(r).path("code").asText()); }
            }
            assertEquals(1,canceled);
            assertEquals(1,db.queryForObject("select count(*) from agent_cart_item where cart_id=(select id from agent_cart where public_id=?)",Integer.class,id));
        } finally { pool.shutdownNow(); }
    }

    @Test void cartRoutesRequireMerchantAuthVersionAndPostIdempotency() throws Exception {
        int before=count("agent_cart");
        assertEquals(401,mvc.perform(post("/carts").contentType("application/json").content(lines(first,"1"))).andReturn().getResponse().getStatus());
        assertEquals(400,mvc.perform(post("/carts").header("Authorization","Bearer cart-test-key")
                .header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(lines(first,"1"))).andReturn().getResponse().getStatus());
        assertEquals(400,call("POST","/carts",lines(first,"1"),null).getResponse().getStatus());
        assertEquals(before,count("agent_cart"));
        String id=create();
        db.update("update product set status='OFFLINE' where id=?",second);
        var r=call("PUT","/carts/"+id,lines(second,"1"),null);
        assertEquals(409,r.getResponse().getStatus());
        assertEquals("STOCK_NOT_ENOUGH",body(r).path("code").asText());
        assertEquals("$.line_items[0].quantity",body(r).path("param").asText());
    }

    @Test void publicContinuationPreviewNeverExposesBuyerOrAllowsMutation() throws Exception {
        String request=lines(first,"1").replace("}]}","}],\"buyer\":{\"name\":\"PRIVATE-NAME\",\"phone\":\"13812345678\",\"email\":\"private@example.com\",\"id\":\"PRIVATE-ID\"}}");
        var created=call("POST","/carts",request,UUID.randomUUID().toString());
        assertEquals(201,created.getResponse().getStatus()); String id=body(created).get("id").asText();
        var preview=mvc.perform(get("/api/cart-previews/"+id)).andReturn();
        assertEquals(200,preview.getResponse().getStatus()); assertEquals("no-store",preview.getResponse().getHeader("Cache-Control"));
        JsonNode data=body(preview).path("data");
        Set<String> fields=new HashSet<>(); data.fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("id","line_items","currency","totals","expires_at"),fields);
        for(String secret:List.of("PRIVATE-NAME","13812345678","private@example.com","PRIVATE-ID","cart-test-key","buyer","merchant_id"))
            assertFalse(data.toString().contains(secret));
        assertEquals(body(created).path("line_items"),data.path("line_items"));
        assertEquals(405,mvc.perform(post("/api/cart-previews/"+id)).andReturn().getResponse().getStatus());
        assertEquals(401,mvc.perform(get("/carts/"+id)).andReturn().getResponse().getStatus());
        call("POST","/carts/"+id+"/cancel",null,UUID.randomUUID().toString());
        assertEquals(404,mvc.perform(get("/api/cart-previews/"+id)).andReturn().getResponse().getStatus());
    }

    /** Anyone can reopen continue_url, so the preview must not wait for (or cause a wait on) the cart's write lock. */
    @Test void previewAnswersWhileAWriterHoldsTheCartLock() throws Exception {
        String id=create();
        CountDownLatch locked=new CountDownLatch(1), release=new CountDownLatch(1);
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            Future<?> writer=pool.submit(()->tx.executeWithoutResult(s->{
                cartRows.findByMerchantIdAndPublicIdForUpdate("cart-test-merchant",id).orElseThrow();
                locked.countDown();
                try { release.await(30,TimeUnit.SECONDS); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            }));
            assertTrue(locked.await(10,TimeUnit.SECONDS));
            var preview=pool.submit(()->service.preview("cart-test-merchant",id)).get(5,TimeUnit.SECONDS);
            assertEquals(id,preview.id());
            release.countDown(); writer.get(10,TimeUnit.SECONDS);
        } finally { release.countDown(); pool.shutdownNow(); }
    }

    /** A missing id or a mistyped path is a 404 for the caller, not a 500. */
    @Test void unknownPathsAreNotServerErrors() throws Exception {
        for(String path:List.of("/carts/","/carts/cart_x/nothing")) {
            assertEquals(404,call("GET",path,null,null).getResponse().getStatus(),path);
        }
        assertEquals(404,mvc.perform(get("/api/cart-previews/")).andReturn().getResponse().getStatus());
    }
}
