package com.padle.core.padelcoreservice.config;

import com.padle.core.application.conduct.americano.AmericanoRoundCommands;
import com.padle.core.application.conduct.playoff.TeamPlayoffMatchCommands;
import com.padle.core.application.conduct.americano.AmericanoScheduling;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({AmericanoRoundCommands.class, AmericanoScheduling.class, TeamPlayoffMatchCommands.class})
class AmericanoApplicationConfiguration {
}
