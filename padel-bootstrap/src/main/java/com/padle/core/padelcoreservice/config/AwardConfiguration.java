package com.padle.core.padelcoreservice.config;

import com.padle.core.application.community.*;
import com.padle.core.application.community.AwardModels.*;
import java.time.Clock;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AwardConfiguration {
    @Bean public AwardService awardService(AwardStore store,
            @Value("${app.community.awards.open:false}") boolean open,
            @Value("${app.community.awards.closes-at:2026-12-27T02:59:00Z}") String deadline,
            @Value("${app.community.awards.self-voting:FORBIDDEN}") SelfVoting selfVoting) {
        return new AwardService(store,new Settings(2026,226,open,deadline.isBlank()?null:Instant.parse(deadline),selfVoting),Clock.systemUTC());
    }
}
