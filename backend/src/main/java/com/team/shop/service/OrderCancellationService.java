package com.team.shop.service;
import com.fasterxml.jackson.databind.JsonNode;
import com.team.shop.domain.*;
import com.team.shop.dto.request.CancelOrderRequest;
import com.team.shop.dto.response.OrderResponse;
import com.team.shop.security.*;
import com.team.shop.exception.ApiBusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
@Service
public class OrderCancellationService {
 @Autowired ChallengeCTransactions c;
 @Autowired CustomerAccess access;
 @Autowired OrderResponseMapper responseMapper;
 public OrderResponse cancelForCustomer(Long id,JsonNode body){return cancel(id,body,access.requireCustomerId(),OrderCancelledBy.CUSTOMER);}
 public OrderResponse cancelForSeller(Long id,JsonNode body,UserIdentity who){requireSeller(who);return cancel(id,body,null,OrderCancelledBy.SELLER);}
 public static void requireSeller(UserIdentity who){if(who==null||!"SELLER".equals(who.role()))throw new ApiBusinessException(403,40301,"无权操作",null);}
 private OrderResponse cancel(Long id,JsonNode body,Long owner,OrderCancelledBy actor){return (OrderResponse)c.run(id,owner,o->{
   var q=CancelOrderRequest.parse(body);
   if(o.getStatus()==OrderStatus.CANCELLED)throw ChallengeCTransactions.error(40911,"订单已取消");
   if(o.getStatus()==OrderStatus.COMPLETED)throw ChallengeCTransactions.error(40911,"订单已完成，不可取消");
   if(actor==OrderCancelledBy.CUSTOMER&&o.getStatus()==OrderStatus.SHIPPED)throw ChallengeCTransactions.error(40911,"订单已开始发货，不可取消");
   if(c.afterSales.existsByOrderId(id))throw ChallengeCTransactions.error(41006,"订单已有售后申请，不可取消");
   if(o.getStatus()!=q.expectedStatus())throw ChallengeCTransactions.error(40904,"订单状态已变化，请刷新后重试");
   c.cancel(o,actor,q.reason());return responseMapper.mapOne(o,actor==OrderCancelledBy.SELLER,true);
 });}
}
