package com.padle.core.padelcoreservice.config;

import com.padle.core.application.community.AsadoModels.Settings;
import com.padle.core.application.community.AsadoService;
import com.padle.core.application.community.AsadoStore;
import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AsadoConfiguration {
    @Bean
    public AsadoService asadoService(AsadoStore store,
            @Value("${app.community.asado.tournament-id:226}") long tournamentId,
            @Value("${app.community.asado.unit-price:20000.00}") BigDecimal unitPrice,
            @Value("${app.community.asado.registration-open:false}") boolean registrationOpen,
            @Value("${app.community.asado.standard-unit-price:33000.00}") BigDecimal standardUnitPrice) {
        return new AsadoService(store, new Settings(tournamentId, unitPrice, registrationOpen, standardUnitPrice));
    }
}
