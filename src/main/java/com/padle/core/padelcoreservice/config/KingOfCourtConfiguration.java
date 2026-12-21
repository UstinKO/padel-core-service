package com.padle.core.padelcoreservice.config;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtCommands;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtNotifications;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class KingOfCourtConfiguration {
    @Bean
    KingOfCourtCommands kingOfCourtCommands(KingOfCourtConduct conduct, KingOfCourtNotifications notifications) {
        return new KingOfCourtCommands(conduct, notifications);
    }
}
