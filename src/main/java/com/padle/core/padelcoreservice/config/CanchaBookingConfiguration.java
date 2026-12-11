package com.padle.core.padelcoreservice.config;

import com.padle.core.application.registration.CanchaBookingLifecycle;
import com.padle.core.application.registration.CanchaBookingStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class CanchaBookingConfiguration {
    @Bean
    public CanchaBookingLifecycle canchaBookingLifecycle(CanchaBookingStore store) {
        return new CanchaBookingLifecycle(store, Clock.systemUTC());
    }
}
