package com.team.shop.service;
import com.team.shop.domain.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.data.domain.PageRequest;
import org.slf4j.*;
import java.util.List;
@Component
public class ChallengeCJobs {
    private static final Logger log=LoggerFactory.getLogger(ChallengeCJobs.class);
    @Autowired ChallengeCTransactions c;
    @Autowired PaymentService payment;
    @Scheduled(initialDelayString="${shop.challenge-c.jobs.initial-delay-ms:10000}",fixedDelayString="${shop.challenge-c.jobs.delay-ms:30000}")
    public void tick(){
        for(Long id:payment.events.findUnprocessedIds(PageRequest.of(0,100)))try{payment.accept(id);}catch(Exception e){log.warn("C payment replay {}: {}",id,e.getClass().getSimpleName());}
        for(Long id:c.orders.findDueUnpaidOrderIds(List.of(ContractVersion.C,ContractVersion.A),List.of(OrderStatus.PLACED,OrderStatus.PENDING_PAYMENT),c.now().minusHours(24),PageRequest.of(0,100)))try{c.run(id,null,o->null);}catch(Exception e){log.warn("C expiry {}: {}",id,e.getClass().getSimpleName());}
    }
}
