package com.team.shop;
import com.fasterxml.jackson.databind.*;
import com.team.shop.domain.*;
import com.team.shop.entity.*;
import com.team.shop.repository.*;
import com.team.shop.service.*;
import com.team.shop.security.JwtUtil;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties={"shop.jwt.secret=challenge-c-r1-secret-0123456789abcdef","shop.admin.initial-password=ChallengeC-Password8","shop.challenge-c.jobs.initial-delay-ms=3600000"})
@AutoConfigureMockMvc
class ChallengeCR1IntegrationTest {
 @DynamicPropertySource static void db(DynamicPropertyRegistry p){
  boolean mysql=System.getProperty("challengec.jdbc.url")!=null;
  p.add("spring.datasource.url",()->System.getProperty("challengec.jdbc.url","jdbc:h2:mem:cr1;MODE=MySQL;DB_CLOSE_DELAY=-1"));
  p.add("spring.datasource.driver-class-name",()->mysql?"com.mysql.cj.jdbc.Driver":"org.h2.Driver");p.add("spring.datasource.username",()->mysql?"root":"sa");p.add("spring.datasource.password",()->"");p.add("spring.jpa.hibernate.ddl-auto",()->mysql?"none":"create-drop");
 }
 @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired JwtUtil jwt;@Autowired TransactionTemplate tx;
 @Autowired CustomerRepository customers;@Autowired ProductRepository products;@Autowired CategoryRepository categories;
 @Autowired ShopOrderRepository orders;@Autowired CustomerAddressRepository addresses;@Autowired CartItemRepository carts;
 @Autowired PaymentAttemptRepository attempts;@Autowired PaymentSuccessRepository successes;@Autowired PaymentProviderEventRepository events;
 @Autowired RefundRecordRepository refunds;@Autowired AfterSaleApplicationRepository afterSales;@Autowired OrderItemRepository items;
 @Autowired PaymentService payment;@Autowired ChallengeCJobs jobs;@Autowired ChallengeCTransactions commands;
 @org.springframework.boot.test.mock.mockito.MockBean java.time.Clock clock;
 @BeforeEach void resetClock(){org.mockito.Mockito.when(clock.getZone()).thenReturn(java.time.ZoneId.of("Asia/Shanghai"));org.mockito.Mockito.when(clock.instant()).thenAnswer(i->java.time.Instant.now());}
 String seller(){return jwt.generate(1L,"SELLER","admin");}
 record Fixture(Customer buyer,Product product,ShopOrder order){}
 Fixture fixture(OrderStatus state,boolean overdue){return tx.execute(s->{
  var now=BusinessTime.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);var buyer=customers.saveAndFlush(new Customer("cr1-"+UUID.randomUUID(),"hash","1",null,now));
  var category=categories.saveAndFlush(new Category("cr1",null));
  var product=products.saveAndFlush(Product.create("cr1","",new BigDecimal("12.30"),10,category));
  var order=ShopOrder.createChallengeC(UUID.randomUUID().toString(),buyer,new BigDecimal("36.90"),overdue?now.minusHours(25):now,new OrderDeliveryAddress("收货人","1",null,"地址"));
  order.addItem(product,"cr1",new BigDecimal("12.30"),new BigInteger("3"),new BigDecimal("36.90"));order.applyStatus(state);orders.saveAndFlush(order);product.deductForOrder(new BigInteger("3"),now);return new Fixture(buyer,product,order);
 });}
 String token(Fixture f){return jwt.generate(f.buyer.getId(),"CUSTOMER",f.buyer.getUsername());}
 JsonNode post(String path,Object body,String token,String key,int expected)throws Exception{
  var q=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path).secure(true).contentType("application/json").content(json.writeValueAsBytes(body));if(token!=null)q.header("Authorization","Bearer "+token);if(key!=null)q.header("Idempotency-Key",key);
  var r=mvc.perform(q).andReturn().getResponse();String text=r.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);assertEquals(expected,r.getStatus(),text);return json.readTree(text);
 }
 JsonNode start(Fixture f,String method)throws Exception{return post("/api/me/orders/"+f.order.getId()+"/payments",Map.of("method",method),token(f),UUID.randomUUID().toString(),201).path("data");}
 void pay(Fixture f)throws Exception {var a=start(f,"ALIPAY");post("/api/me/orders/"+f.order.getId()+"/payments/"+a.path("attemptId").asText()+"/simulate-result",Map.of("outcome","SUCCESS"),token(f),null,200);}
 @Test void allChannelsAndDuplicateSuccessAndRefund()throws Exception {
  for(var method:PaymentMethod.values()){
   var f=fixture(OrderStatus.PENDING_PAYMENT,false);var a=start(f,method.name());var path="/api/me/orders/"+f.order.getId()+"/payments/"+a.path("attemptId").asText()+"/simulate-result";
   post(path,Map.of("outcome","SUCCESS"),token(f),null,200);post(path,Map.of("outcome","SUCCESS"),token(f),null,200);
   assertEquals(OrderStatus.PAID,orders.findById(f.order.getId()).orElseThrow().getStatus());assertTrue(successes.existsByOrderId(f.order.getId()));
   var reject=post("/api/me/orders/"+f.order.getId()+"/payments",Map.of("method",method.name()),token(f),UUID.randomUUID().toString(),409);assertEquals(41002,reject.path("code").asInt());
   post("/api/me/orders/"+f.order.getId()+"/cancel",Map.of("expectedStatus","PAID"),token(f),null,200);
   assertEquals(new BigInteger("10"),products.findById(f.product.getId()).orElseThrow().getStock());assertEquals(1,refunds.findByOrderIdOrderByIdAsc(f.order.getId()).size());
  }
 }
 @Test void failureSwitchAndReplay()throws Exception {
  var f=fixture(OrderStatus.PENDING_PAYMENT,false);var old=start(f,"BANK_CARD");var a=start(f,"WECHAT");
  assertEquals(PaymentAttemptStatus.VOIDED,attempts.findById(old.path("attemptId").asLong()).orElseThrow().getStatus());
  post("/api/me/orders/"+f.order.getId()+"/payments/"+old.path("attemptId").asText()+"/simulate-result",Map.of("outcome","SUCCESS"),token(f),null,409);
  post("/api/me/orders/"+f.order.getId()+"/payments/"+a.path("attemptId").asText()+"/simulate-result",Map.of("outcome","ABANDON"),token(f),null,409);
  var retry=start(f,"CREDIT_CARD");
  tx.executeWithoutResult(s->{var attempt=attempts.findById(retry.path("attemptId").asLong()).orElseThrow();events.saveAndFlush(new PaymentProviderEvent(attempt,"lost-callback",PaymentProviderOutcome.SUCCESS,BusinessTime.now()));});
  jobs.tick();assertTrue(successes.existsByOrderId(f.order.getId()));assertEquals(new BigInteger("7"),products.findById(f.product.getId()).orElseThrow().getStock());
 }
 @Test void expiryCommitsDespite409AndIsIdempotent()throws Exception{
  var f=fixture(OrderStatus.PENDING_PAYMENT,true);post("/api/me/orders/"+f.order.getId()+"/payments",Map.of("method","ALIPAY"),token(f),UUID.randomUUID().toString(),409);
  jobs.tick();jobs.tick();var o=orders.findById(f.order.getId()).orElseThrow();assertEquals(OrderStatus.CANCELLED,o.getStatus());assertEquals(OrderCancelledBy.SYSTEM,o.getCancelledBy());assertEquals(new BigInteger("10"),products.findById(f.product.getId()).orElseThrow().getStock());assertTrue(refunds.findByOrderIdOrderByIdAsc(o.getId()).isEmpty());
 }
 @Test void rolesAndNewStateMachine()throws Exception{
  var f=fixture(OrderStatus.PENDING_PAYMENT,false);
  post("/api/admin/orders/"+f.order.getId()+"/actions",Map.of("action","CONFIRM","expectedStatus","PENDING_PAYMENT"),seller(),null,409);
  post("/api/me/orders/"+f.order.getId()+"/payments",Map.of("method","ALIPAY"),seller(),UUID.randomUUID().toString(),403);
  pay(f);post("/api/admin/orders/"+f.order.getId()+"/actions",Map.of("action","COMPLETE","expectedStatus","PAID"),seller(),null,409);
  post("/api/admin/orders/"+f.order.getId()+"/actions",Map.of("action","CONFIRM","expectedStatus","PAID"),seller(),null,200);
 }
 @Test void afterSaleMutualExclusionAndPartialReturnRefund()throws Exception{
  var f=fixture(OrderStatus.PENDING_PAYMENT,false);pay(f);
  Long application=tx.execute(s->{var o=orders.findById(f.order.getId()).orElseThrow();o.applyStatus(OrderStatus.SHIPPED);return afterSales.saveAndFlush(new AfterSaleApplication(items.findByOrderIdOrderByProductIdAsc(o.getId()).get(0),o.getCustomer(),BigInteger.ONE,"问题",null,BusinessTime.now())).getId();});
  assertEquals(41006,post("/api/admin/orders/"+f.order.getId()+"/cancel",Map.of("expectedStatus","SHIPPED"),seller(),null,409).path("code").asInt());
  post("/api/me/orders/"+f.order.getId()+"/confirm-receipt",Map.of("expectedStatus","SHIPPED"),token(f),null,200);
  post("/api/admin/after-sales/"+application+"/result",Map.of("result","RETURN_REFUND"),seller(),null,200);
  post("/api/admin/after-sales/"+application+"/result",Map.of("result","RETURN_REFUND"),seller(),null,409);
  assertEquals(new BigInteger("8"),products.findById(f.product.getId()).orElseThrow().getStock());assertEquals(new BigDecimal("12.30"),refunds.findByOrderIdOrderByIdAsc(f.order.getId()).get(0).getAmount());assertEquals(OrderStatus.COMPLETED,orders.findById(f.order.getId()).orElseThrow().getStatus());
 }
 @Test void simultaneousCancellationsRestoreOnlyOnce()throws Exception{
  var f=fixture(OrderStatus.PENDING_PAYMENT,false);pay(f);var barrier=new CyclicBarrier(2);var pool=Executors.newFixedThreadPool(2);
  try{var tasks=new ArrayList<Future<?>>();for(int i=0;i<2;i++)tasks.add(pool.submit(()->{try{barrier.await();commands.run(f.order.getId(),null,o->{commands.cancel(o,OrderCancelledBy.SELLER,null);return null;});}catch(com.team.shop.exception.ApiBusinessException expected){}catch(Exception e){throw new RuntimeException(e);}}));for(var t:tasks)t.get(15,TimeUnit.SECONDS);}finally{pool.shutdownNow();}
  assertEquals(new BigInteger("10"),products.findById(f.product.getId()).orElseThrow().getStock());assertEquals(1,refunds.findByOrderIdOrderByIdAsc(f.order.getId()).size());
 }
 @Test void checkoutAddressTokenConsumption()throws Exception{
  var f=fixture(OrderStatus.PENDING_PAYMENT,false);
  var address=addresses.saveAndFlush(new CustomerAddress(f.buyer,"收货人","1",null,"固定地址",true,BusinessTime.now()));
  var row=post("/api/me/cart/items",Map.of("productId",f.product.getId().toString()),token(f),UUID.randomUUID().toString(),200).path("data").path("cartItemId").asText();
  var confirmation=post("/api/me/checkout/confirmations",Map.of("cartItemIds",List.of(row)),token(f),null,200).path("data").path("confirmationToken").asText();
  post("/api/me/orders",Map.of("confirmationToken",confirmation),token(f),UUID.randomUUID().toString(),400);
  var result=post("/api/me/orders",Map.of("confirmationToken",confirmation,"addressId",address.getId().toString()),token(f),UUID.randomUUID().toString(),201);
  assertEquals("PENDING_PAYMENT",result.path("data").path("status").asText());
  post("/api/me/orders",Map.of("confirmationToken",confirmation,"addressId",address.getId().toString()),token(f),UUID.randomUUID().toString(),409);
 }
 @Test void exactDeadlineAndPaidOrdersNeverExpire()throws Exception{
  var f=fixture(OrderStatus.PENDING_PAYMENT,false);var paid=fixture(OrderStatus.PENDING_PAYMENT,false);pay(paid);
  try{
   var instant=f.order.getCreatedAt().plusHours(24).atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant();
   org.mockito.Mockito.doReturn(instant).when(clock).instant();
   post("/api/me/orders/"+f.order.getId()+"/payments",Map.of("method","ALIPAY"),token(f),UUID.randomUUID().toString(),409);
   jobs.tick();assertEquals(OrderStatus.PAID,orders.findById(paid.order.getId()).orElseThrow().getStatus());
   assertEquals(OrderStatus.CANCELLED,orders.findById(f.order.getId()).orElseThrow().getStatus());
  }finally{org.mockito.Mockito.reset(clock);}
 }
 @Test void secureTransportAndOtherBuyerCannotPay()throws Exception{
  var f=fixture(OrderStatus.PENDING_PAYMENT,false);var stranger=fixture(OrderStatus.PENDING_PAYMENT,false);
  post("/api/me/orders/"+f.order.getId()+"/payments",Map.of("method","ALIPAY"),token(stranger),UUID.randomUUID().toString(),403);
  var reply=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/me/orders/"+f.order.getId()+"/payments").header("Authorization","Bearer "+token(f)).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content("{\"method\":\"ALIPAY\"}")).andReturn().getResponse();
  assertEquals(400,reply.getStatus());assertFalse(successes.existsByOrderId(f.order.getId()));
 }
 @Test void deadlineCrossedWhileAcceptingResultAlsoCommitsCancellation()throws Exception{
  var f=fixture(OrderStatus.PENDING_PAYMENT,false);var attempt=start(f,"ALIPAY");
  Long event=tx.execute(s->events.saveAndFlush(new PaymentProviderEvent(attempts.findById(attempt.path("attemptId").asLong()).orElseThrow(),"cross-boundary",PaymentProviderOutcome.SUCCESS,BusinessTime.now())).getId());
  var due=f.order.dueAt().atZone(java.time.ZoneId.of("Asia/Shanghai")).toInstant();
  try{
   org.mockito.Mockito.when(clock.instant()).thenReturn(due.minusNanos(1000),due);
   assertThrows(com.team.shop.exception.ApiBusinessException.class,()->payment.accept(event));
   assertEquals(OrderStatus.CANCELLED,orders.findById(f.order.getId()).orElseThrow().getStatus());assertFalse(successes.existsByOrderId(f.order.getId()));
  }finally{org.mockito.Mockito.reset(clock);}
 }
 @Test void paymentRacesCancellation()throws Exception{
  var f=fixture(OrderStatus.PENDING_PAYMENT,false);var a=start(f,"ALIPAY");var barrier=new CyclicBarrier(2);var pool=Executors.newFixedThreadPool(2);
  try{
   var paymentResult=pool.submit(()->{barrier.await();var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/me/orders/"+f.order.getId()+"/payments/"+a.path("attemptId").asText()+"/simulate-result").secure(true).header("Authorization","Bearer "+token(f)).contentType("application/json").content("{\"outcome\":\"SUCCESS\"}")).andReturn().getResponse();assertTrue(response.getStatus()==200||response.getStatus()==409);return null;});
   var cancel=pool.submit(()->{barrier.await();commands.run(f.order.getId(),null,o->{commands.cancel(o,OrderCancelledBy.SELLER,null);return null;});return null;});
   paymentResult.get(15,TimeUnit.SECONDS);cancel.get(15,TimeUnit.SECONDS);
  }finally{pool.shutdownNow();}
  assertEquals(OrderStatus.CANCELLED,orders.findById(f.order.getId()).orElseThrow().getStatus());assertEquals(new BigInteger("10"),products.findById(f.product.getId()).orElseThrow().getStock());
  assertEquals(successes.existsByOrderId(f.order.getId())?1:0,refunds.findByOrderIdOrderByIdAsc(f.order.getId()).size());
 }
}
