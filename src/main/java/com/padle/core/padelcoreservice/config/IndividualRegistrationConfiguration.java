package com.padle.core.padelcoreservice.config;

import com.padle.core.application.registration.IndividualRegistrationCommand;
import com.padle.core.application.registration.TournamentRegistrations;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class IndividualRegistrationConfiguration {
    @Bean
    IndividualRegistrationCommand individualRegistrationCommand(TournamentRegistrations registrations) {
        return new IndividualRegistrationCommand(registrations);
    }
}
