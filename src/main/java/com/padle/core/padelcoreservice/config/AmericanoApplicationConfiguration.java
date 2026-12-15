package com.padle.core.padelcoreservice.config;

import com.padle.core.application.conduct.americano.AmericanoRoundCommands;
import com.padle.core.application.conduct.playoff.TeamPlayoffMatchCommands;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({AmericanoRoundCommands.class, TeamPlayoffMatchCommands.class})
class AmericanoApplicationConfiguration {
}
