package com.padle.core.padelcoreservice.config;

import com.padle.core.application.conduct.history.ConductRevision;
import com.padle.core.application.conduct.playoff.PlayoffCourtCommands;
import com.padle.core.application.conduct.playoff.PlayoffMatchOperations;
import com.padle.core.application.conduct.playoff.PlayoffPairCommands;
import com.padle.core.application.conduct.playoff.PlayoffPhaseQueries;
import com.padle.core.application.conduct.playoff.PlayoffRoster;
import com.padle.core.application.conduct.playoff.PlayoffStageTransitions;
import com.padle.core.application.conduct.playoff.PlayoffTournamentCommands;
import com.padle.core.application.conduct.playoff.SoloRosterTeams;
import com.padle.core.application.conduct.playoff.TeamPlayoffQuarterFinals;
import com.padle.core.application.conduct.playoff.TeamPlayoffWrites;
import com.padle.core.application.conduct.playoff.TeamQualificationScheduling;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import({PlayoffStageTransitions.class, PlayoffPhaseQueries.class, PlayoffRoster.class, PlayoffTournamentCommands.class, SoloRosterTeams.class, TeamPlayoffQuarterFinals.class, TeamQualificationScheduling.class})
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
