package com.team.shop.service;

import com.team.shop.domain.*;
import com.team.shop.entity.*;
import com.team.shop.repository.*;
import com.team.shop.security.CustomerAccess;
import com.team.shop.dto.request.ChallengeBRequestParser;
import com.team.shop.exception.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.stereotype.Service;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import static com.team.shop.service.ChallengeCTransactions.*;

@Service
public class PaymentService {
    @Autowired ChallengeCTransactions c;
    @Autowired CustomerAccess access;
    @Autowired PaymentAttemptRepository attempts;
    @Autowired PaymentProviderEventRepository events;
    @Autowired PaymentSuccessRepository successes;
    @Value("${payment.provider:simulated}") String provider;
    public static String hash(String s){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    public static Map<String,Object> view(PaymentAttempt a){Map<String,Object> m=new LinkedHashMap<>();m.put("attemptId",a.getId().toString());m.put("orderId",a.getOrder().getId().toString());m.put("method",a.getMethod());m.put("status",a.getStatus());m.put("createdAt",a.getCreatedAt());m.put("finishedAt",a.getFinishedAt());return m;}
    public record StartReply(Object data,boolean created) {}
    public StartReply start(Long id, PaymentMethod method,String key){
        Long owner=access.requireCustomerId();String requestKey=ChallengeBRequestParser.requireIdempotencyKey(key);
        return (StartReply)c.run(id,owner,o->{
            if(o.getPaidAt()!=null||successes.existsByOrderId(id)) throw error(41002,"订单已支付，请勿重复支付");
            if(o.getStatus()==OrderStatus.CANCELLED) throw error(40911,"订单已取消");
            if(o.getStatus()!=OrderStatus.PENDING_PAYMENT) throw error(40911,"当前订单状态不可支付");
            var prior=attempts.findByOrderIdAndRequestKey(id,requestKey);
            if(prior.isPresent()) {if(!prior.get().getRequestHash().equals(hash(method.name())))throw error(41013,"同一请求键不能用于不同请求");return new StartReply(view(prior.get()),false);}
            var active=attempts.findProcessingByOrderIdForUpdate(id);
            if(active.isPresent()&&active.get().getMethod()==method)return new StartReply(view(active.get()),false);
            active.ifPresent(a->{a.finish(PaymentAttemptStatus.VOIDED,c.now());attempts.flush();});
            var a=attempts.saveAndFlush(new PaymentAttempt(o,method,requestKey,hash(method.name()),c.now()));
            o.bindActivePaymentAttempt(a.getId());return new StartReply(view(a),true);
        });
    }
    public Object info(Long id){Long owner=access.requireCustomerId();return c.tx.execute(s->{
        var o=c.orders.findById(id).orElseThrow(()->new NotFoundException("订单不存在",40405));
        access.requireOrderOwner(o.getCustomer().getId());return info(o);
    });}
    public Map<String,Object> info(ShopOrder o){
        Map<String,Object> m=new LinkedHashMap<>();var paid=successes.findByOrderId(o.getId());
        m.put("status",!o.isChallengeC()?"UNKNOWN":paid.isPresent()?"PAID":"UNPAID");m.put("method",paid.map(PaymentSuccess::getMethod).orElse(null));m.put("paidAt",o.getPaidAt());
        m.put("activeAttempt",o.getActivePaymentAttemptId()==null?null:attempts.findById(o.getActivePaymentAttemptId()).map(PaymentService::view).orElse(null));return m;
    }
    /** Durable simulator event commits separately, so a crashed consumer can replay it. */
    public Long record(Long id,Long attemptId,PaymentProviderOutcome outcome){
        if(!"simulated".equals(provider))throw new ApiBusinessException(404,40401,"模拟支付未启用",null);
        return (Long)c.run(id,access.requireCustomerId(),o->{
            var a=attempts.findByIdForUpdate(attemptId).orElseThrow(()->new NotFoundException("支付尝试不存在"));
            if(!a.getOrder().getId().equals(id))throw new ApiBusinessException(403,40302,"无权操作",null);
            String eventKey="simulated-result";
            var existing=events.findByAttemptIdAndEventKey(attemptId,eventKey);
            if(existing.isPresent()){if(existing.get().getOutcome()!=outcome)throw error(41013,"同一请求键不能用于不同请求");return existing.get().getId();}
            if(o.getStatus()==OrderStatus.CANCELLED)throw error(40911,"订单已取消");
            return events.saveAndFlush(new PaymentProviderEvent(a,eventKey,outcome,c.now())).getId();
        });
    }
    public Object accept(Long eventId){
        Long orderId=c.tx.execute(s->events.findById(eventId).orElseThrow().getOrder().getId());
        // Expiry must commit even when the result cannot be applied. run handles that boundary.
        try{return c.run(orderId,null,o->{
            var e=events.findById(eventId).orElseThrow();var a=attempts.findByIdForUpdate(e.getAttempt().getId()).orElseThrow();
            if(e.isProcessed())return a.getStatus()==PaymentAttemptStatus.FAILED?refuse(41001,"支付失败，请重试"):view(a);
            var at=c.now();
            // Time may cross the deadline after run's initial check while acquiring the attempt row.
            if(o.getStatus()==OrderStatus.PENDING_PAYMENT&&!at.isBefore(o.dueAt())){
                c.expire(o);e.markIgnored("订单已到期",at);return refuse(40911,"订单已取消");
            }
            if(o.getStatus()!=OrderStatus.PENDING_PAYMENT||!Objects.equals(o.getActivePaymentAttemptId(),a.getId())||a.getStatus()!=PaymentAttemptStatus.PROCESSING){e.markIgnored("尝试已失效或订单不再待付",at);return refuse(o.getStatus()==OrderStatus.CANCELLED?40911:41001,o.getStatus()==OrderStatus.CANCELLED?"订单已取消":"支付失败，请重试");}
            a.recordProviderResult(e.getOutcome(),e.getOccurredAt());
            if(e.getOutcome()!=PaymentProviderOutcome.SUCCESS){a.finish(PaymentAttemptStatus.FAILED,at);e.markApplied(at);return refuse(41001,"支付失败，请重试",view(a));}
            a.finish(PaymentAttemptStatus.SUCCEEDED,at);o.recordPaidAt(at);o.applyStatus(OrderStatus.PAID);
            successes.saveAndFlush(new PaymentSuccess(o,a,at));e.markApplied(at);return view(a);
        });}catch(ApiBusinessException ex){
            // An expired order was cancelled in the preceding committed transaction. Close its inbox entry.
            c.tx.executeWithoutResult(s->{var e=events.findById(eventId).orElseThrow();if(!e.isProcessed())e.markIgnored("订单已取消或到期",c.now());});throw ex;
        }
    }
}
