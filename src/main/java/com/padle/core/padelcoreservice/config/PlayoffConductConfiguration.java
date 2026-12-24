package com.padle.core.padelcoreservice.config;

import com.padle.core.application.conduct.history.ConductRevision;
import com.padle.core.application.conduct.playoff.PlayoffCourtCommands;
import com.padle.core.application.conduct.playoff.PlayoffMatchOperations;
import com.padle.core.application.conduct.playoff.PlayoffPairCommands;
import com.padle.core.application.conduct.playoff.TeamPlayoffWrites;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class PlayoffConductConfiguration {
    @Bean
    PlayoffPairCommands playoffPairCommands(TeamPlayoffWrites storage, PlayoffMatchOperations matches) {
        return new PlayoffPairCommands(storage, matches);
    }

    @Bean
    PlayoffCourtCommands playoffCourtCommands(TeamPlayoffWrites storage, PlayoffMatchOperations matches,
                                               ConductRevision revision) {
        return new PlayoffCourtCommands(storage, matches, revision);
    }
}
