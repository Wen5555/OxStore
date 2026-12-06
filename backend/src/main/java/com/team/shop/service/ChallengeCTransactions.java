package com.team.shop.service;

import com.team.shop.domain.*;
import com.team.shop.entity.*;
import com.team.shop.repository.*;
import com.team.shop.exception.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Function;

/** One customer/order mutex for every C command. Business refusals after expiry leave the cancellation committed. */
@Service
public class ChallengeCTransactions {
    @Autowired TransactionTemplate tx;
    @Autowired CustomerRepository customers;
    @Autowired ShopOrderRepository orders;
    @Autowired ProductRepository products;
    @Autowired OrderItemRepository items;
    @Autowired PaymentAttemptRepository attempts;
    @Autowired PaymentSuccessRepository successes;
    @Autowired RefundRecordRepository refunds;
    @Autowired AfterSaleApplicationRepository afterSales;
    @Autowired EntityManager em;
    @Autowired Clock clock;
    public LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
    public record Refusal(int http,int code,String message,Object data) {}
    public static Refusal refuse(int code,String message) { return new Refusal(409,code,message,null); }
    public static Refusal refuse(int code,String message,Object data) { return new Refusal(409,code,message,data); }
    public static ApiBusinessException error(int code,String message) { return new ApiBusinessException(409,code,message,null); }
    public Object run(Long id, Long owner, Function<ShopOrder,Object> command) {
        if(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("C命令不能嵌套在调用方事务中");
        // Resolve the immutable owner outside the command transaction: under MySQL REPEATABLE READ,
        // a nonlocking SELECT before waiting for the customer mutex would create an obsolete snapshot.
        Long customerId=orders.findCustomerIdById(id).orElseThrow(()->new NotFoundException("订单不存在",40405));
        if(owner!=null&&!owner.equals(customerId)) throw new ApiBusinessException(403,40302,"无权操作该订单",null);
        Object result=tx.execute(s -> {
            customers.findByIdForUpdate(customerId).orElseThrow(()->new NotFoundException("顾客不存在"));
            ShopOrder order=orders.findByIdForUpdate(id).orElseThrow(()->new NotFoundException("订单不存在",40405));
            em.refresh(order,LockModeType.PESSIMISTIC_WRITE);
            if(!customerId.equals(order.getCustomer().getId()))throw new IllegalStateException("订单归属发生变化");
            if(!order.isChallengeC()) throw error(40911,"历史B订单只读");
            if(expire(order)) return refuse(40911,"订单已取消");
            return command.apply(order);
        });
        if(result instanceof Refusal r) throw new ApiBusinessException(r.http(),r.code(),r.message(),r.data());
        return result;
    }
    public boolean expire(ShopOrder o) {
        if((o.getStatus()==OrderStatus.PENDING_PAYMENT||o.getStatus()==OrderStatus.PLACED)&&o.getPaidAt()==null&&!now().isBefore(o.dueAt())) {
            cancel(o,OrderCancelledBy.SYSTEM,null);return true;
        }
        return false;
    }
    public void cancel(ShopOrder o, OrderCancelledBy actor,String reason) {
        if(o.getStatus()==OrderStatus.CANCELLED) throw error(40911,"订单已取消");
        if(o.getStatus()==OrderStatus.COMPLETED) throw error(40911,"订单已完成，不可取消");
        if(actor==OrderCancelledBy.CUSTOMER&&o.getStatus()==OrderStatus.SHIPPED) throw error(40911,"订单已开始发货，不可取消");
        if(afterSales.existsByOrderId(o.getId())) throw error(41006,"订单已有售后申请，不可取消");
        List<OrderItem> lines=items.findByOrderIdOrderByProductIdAsc(o.getId());
        if(lines.isEmpty()) throw new IllegalStateException("订单缺少明细");
        var at=now();
        for(var line:lines) {
            Product p=products.findByIdForUpdate(line.getProduct().getId()).orElseThrow();
            em.refresh(p,LockModeType.PESSIMISTIC_WRITE);
            p.restoreForCancelledOrder(line.getQuantitySnapshot(),at);
        }
        attempts.findProcessingByOrderIdForUpdate(o.getId()).ifPresent(a->a.finish(PaymentAttemptStatus.VOIDED,at));
        o.markCancelled(actor,reason,at);
        if(o.getPaidAt()!=null) refunds.save(new RefundRecord(RefundSourceType.CANCELLATION,o.getId(),o,o.getTotalAmount(),at));
        em.flush();
    }
}
