package com.team.shop.config;
import java.time.*;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;
@Configuration
@EnableScheduling
public class ChallengeCConfig {
    @Bean public Clock businessClock(){return Clock.system(ZoneId.of("Asia/Shanghai"));}
}
