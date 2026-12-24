package com.padle.core.padelcoreservice.config;

import com.padle.core.application.roundrobin.RoundRobinMatchCommands;
import com.padle.core.application.roundrobin.RoundRobinFinishCommand;
import com.padle.core.application.roundrobin.RoundRobinPositionCommand;
import com.padle.core.application.roundrobin.RoundRobinRankingQuery;
import com.padle.core.application.roundrobin.RoundRobinScheduling;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({RoundRobinScheduling.class, RoundRobinRankingQuery.class, RoundRobinPositionCommand.class, RoundRobinFinishCommand.class, RoundRobinMatchCommands.class})
public class RoundRobinApplicationConfiguration {
}
