package com.team.shop.controller;
import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.domain.*;
import com.team.shop.dto.ApiResponse;
import com.team.shop.dto.request.ChallengeBRequestParser;
import com.team.shop.exception.ApiBusinessException;
import com.team.shop.service.*;
import com.team.shop.security.UserIdentity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
@RestController
public class ChallengeCCommandController {
 @org.springframework.beans.factory.annotation.Autowired jakarta.servlet.http.HttpServletRequest request;
 @org.springframework.beans.factory.annotation.Value("${payment.require-https:true}") boolean requireHttps;
 private void secure(){if(requireHttps&&!request.isSecure())throw new ApiBusinessException(400,40002,"请通过HTTPS支付",null);}
 private final PaymentService payment;private final OrderCommandService orders;private final AfterSaleResultService results;
 public ChallengeCCommandController(PaymentService payment,OrderCommandService orders,AfterSaleResultService results){this.payment=payment;this.orders=orders;this.results=results;}
 @PostMapping("/api/me/orders/{id}/payments")
 public ResponseEntity<?> pay(@PathVariable Long id,@RequestBody JsonNode body,@RequestHeader(value="Idempotency-Key",required=false)String key){
  secure();ChallengeBRequestParser.requireObjectWithFields(body,"method");PaymentMethod method;
  try{method=PaymentMethod.valueOf(ChallengeBRequestParser.requireTextField(body,"method"));}catch(IllegalArgumentException e){throw new ApiBusinessException(400,40002,"支付方式无效",null);}
  var reply=payment.start(id,method,key);return ResponseEntity.status(reply.created()?201:200).body(ApiResponse.ok("支付处理中",reply.data()));
 }
 @GetMapping("/api/me/orders/{id}/payment") public Object info(@PathVariable Long id){return ApiResponse.ok(payment.info(id));}
 @PostMapping("/api/me/orders/{id}/payments/{attemptId}/simulate-result")
 public Object simulate(@PathVariable Long id,@PathVariable Long attemptId,@RequestBody JsonNode body){
  secure();ChallengeBRequestParser.requireObjectWithFields(body,"outcome");PaymentProviderOutcome outcome;
  try{outcome=PaymentProviderOutcome.valueOf(ChallengeBRequestParser.requireTextField(body,"outcome"));}catch(IllegalArgumentException e){throw new ApiBusinessException(400,40002,"模拟结果无效",null);}
  return ApiResponse.ok(payment.accept(payment.record(id,attemptId,outcome)));
 }
 @PostMapping("/api/me/orders/{id}/confirm-receipt") public Object receive(@PathVariable Long id,@RequestBody JsonNode body){return ApiResponse.ok(orders.receive(id,body));}
 @PostMapping("/api/admin/after-sales/{id}/result") public Object result(@PathVariable Long id,@RequestBody JsonNode body,@AuthenticationPrincipal UserIdentity who){
  ChallengeBRequestParser.requireObjectWithFields(body,"result");AfterSaleResult result;
  try{result=AfterSaleResult.valueOf(ChallengeBRequestParser.requireTextField(body,"result"));}catch(IllegalArgumentException e){throw new ApiBusinessException(400,40002,"售后结果无效",null);}
  return ApiResponse.ok(results.register(id,result,who));
 }
}
