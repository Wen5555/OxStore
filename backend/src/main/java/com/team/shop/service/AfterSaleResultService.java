package com.team.shop.service;
import com.team.shop.domain.*;
import com.team.shop.security.UserIdentity;
import com.team.shop.exception.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.util.*;
@Service
public class AfterSaleResultService {
 @Autowired ChallengeCTransactions c;
 @Autowired com.team.shop.repository.AfterSaleAttachmentRepository attachments;
 public Object register(Long id,AfterSaleResult result,UserIdentity who){
  OrderCancellationService.requireSeller(who);
  Long orderId=c.tx.execute(s->c.afterSales.findById(id).orElseThrow(()->new NotFoundException("售后申请不存在")).getOrder().getId());
  return c.run(orderId,null,o->{
   var a=c.afterSales.findByIdForUpdate(id).orElseThrow();
   if(a.getStatus()==AfterSaleStatus.PROCESSED)throw ChallengeCTransactions.error(41012,"售后结果已登记");
   if(o.getStatus()!=OrderStatus.SHIPPED&&o.getStatus()!=OrderStatus.COMPLETED)throw ChallengeCTransactions.error(41009,"当前订单状态不可申请售后");
   var at=c.now();a.registerResult(result,at);
   if(result==AfterSaleResult.RETURN||result==AfterSaleResult.RETURN_REFUND){var p=c.products.findByIdForUpdate(a.getOrderItem().getProduct().getId()).orElseThrow();c.em.refresh(p,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);p.restoreForCancelledOrder(a.getQuantity(),at);}
   var amount=a.getOrderItem().getUnitPriceSnapshot().multiply(new BigDecimal(a.getQuantity()));
   if(result==AfterSaleResult.REFUND||result==AfterSaleResult.RETURN_REFUND)c.refunds.save(new com.team.shop.entity.RefundRecord(RefundSourceType.AFTER_SALE,id,o,amount,at));
   Map<String,Object> data=new LinkedHashMap<>();data.put("afterSaleId",id.toString());data.put("orderId",orderId.toString());data.put("status",a.getStatus());data.put("result",a.getResult());data.put("processedAt",at);data.put("refundAmount",(result==AfterSaleResult.REFUND||result==AfterSaleResult.RETURN_REFUND)?amount.toPlainString():null);data.put("orderNo",o.getOrderNo());data.put("orderItemId",a.getOrderItem().getId().toString());data.put("productId",a.getOrderItem().getProduct().getId().toString());data.put("productName",a.getOrderItem().getProductNameSnapshot());data.put("customerId",a.getCustomer().getId().toString());data.put("customerName",a.getCustomer().getUsername());data.put("quantity",a.getQuantity().toString());data.put("title",a.getTitle());data.put("description",a.getDescription());data.put("submittedAt",a.getSubmittedAt());data.put("images",attachments.findByApplicationIdOrderByIdAsc(id).stream().map(f->Map.of("attachmentId",f.getId().toString(),"url","/api/after-sale-attachments/"+f.getId()+"/content","originalName",f.getOriginalName())).toList());
   data.put("refund",c.refunds.findBySourceTypeAndSourceId(RefundSourceType.AFTER_SALE,id).map(f->Map.of("refundId",f.getId().toString(),"source",f.getSourceType().name(),"sourceId",id.toString(),"amount",f.getAmount().toPlainString(),"status",f.getStatus().name(),"refundedAt",f.getRefundedAt(),"description","原路退回")).orElse(null));return data;
  });
 }
}
