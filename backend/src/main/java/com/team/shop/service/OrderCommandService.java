package com.team.shop.service;
import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.domain.*;
import com.team.shop.dto.request.ChallengeBRequestParser;
import com.team.shop.dto.response.OrderResponse;
import com.team.shop.security.*;
import com.team.shop.exception.*;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
@Service
public class OrderCommandService {
 @Autowired ChallengeCTransactions c;
 @Autowired CustomerAccess access;
 @Autowired OrderResponseMapper responseMapper;
 @Autowired ShippingService shipping;
 public OrderResponse advance(Long id,JsonNode body,UserIdentity who){
  OrderCancellationService.requireSeller(who);
  return (OrderResponse)c.run(id,null,o->{
   ChallengeBRequestParser.requireObjectWithFields(body,"action","expectedStatus","carrierCode","trackingNo");
   OrderStateMachine.Action action;OrderStatus expected;
   try{action=OrderStateMachine.Action.valueOf(ChallengeBRequestParser.requireTextField(body,"action"));expected=OrderStatus.valueOf(ChallengeBRequestParser.requireTextField(body,"expectedStatus"));}catch(IllegalArgumentException ex){throw new ApiBusinessException(400,40002,"订单动作或状态格式不正确",null);}
   if(o.getStatus()==OrderStatus.CANCELLED)throw ChallengeCTransactions.error(40911,action==OrderStateMachine.Action.SHIP?"订单已取消，不可发货":"订单已取消");
   if(o.getPaidAt()==null&&(action==OrderStateMachine.Action.CONFIRM||action==OrderStateMachine.Action.SHIP))throw ChallengeCTransactions.error(action==OrderStateMachine.Action.CONFIRM?41003:41004,action==OrderStateMachine.Action.CONFIRM?"订单尚未支付，无法确认":"订单尚未支付，无法发货");
   var next=OrderStateMachine.next(o.getStatus(),expected,action);
   if(action==OrderStateMachine.Action.SHIP){
    if(!body.path("carrierCode").isTextual()||!body.path("trackingNo").isTextual())throw new ApiBusinessException(400,41005,"请选择物流服务商并填写运单号",null);
    shipping.createLogistics(o,body.path("carrierCode").asText(),body.path("trackingNo").asText());
   }else if(body.has("carrierCode")||body.has("trackingNo"))throw new ApiBusinessException(400,40002,"请求包含未知字段",null);
   o.applyStatus(next);return responseMapper.mapOne(o,true,true);
  });
 }
 /** AG-030: the buyer adds the address an Agent order was placed without; same order lock as shipping. */
 public OrderResponse supplyAddress(Long id,JsonNode body){return (OrderResponse)c.run(id,access.requireCustomerId(),o->{
  ChallengeBRequestParser.requireObjectWithFields(body,"recipient","phone","region","detail");
  var fields=CustomerAddressService.parseFields(body);
  o.supplyDeliveryAddress(new com.team.shop.entity.OrderDeliveryAddress(fields.recipient(),fields.phone(),fields.region(),fields.detail()));
  return responseMapper.mapOne(o,false,true);
 });}
 public OrderResponse receive(Long id,JsonNode body){return (OrderResponse)c.run(id,access.requireCustomerId(),o->{
  ChallengeBRequestParser.requireObjectWithFields(body,"expectedStatus");
  if(o.getStatus()!=OrderStatus.SHIPPED)throw ChallengeCTransactions.error(40911,"当前订单状态不可确认收货");
  if(!"SHIPPED".equals(ChallengeBRequestParser.requireTextField(body,"expectedStatus")))throw ChallengeCTransactions.error(40904,"订单状态已变化，请刷新后重试");
  o.applyStatus(OrderStatus.COMPLETED);return responseMapper.mapOne(o,false,true);
 });}
}
