package com.padle.core.persistence.conduct.americano;

import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.EventState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchDraft;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.Participant;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.RoundDraft;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.RoundState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamDraft;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", imports = AmericanoRoundStatus.class, unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface TeamPlayoffWriteMapper {
    AmericanoTeam team(TeamDraft draft);

    AmericanoRound round(RoundDraft draft);

    @Mapping(target = "status", defaultExpression = "java(AmericanoRoundStatus.PENDING)")
    @Mapping(target = "priority", defaultValue = "false")
    @Mapping(target = "pairingConfirmed", defaultValue = "false")
    AmericanoMatch match(MatchDraft draft);

    default Tournament tournament(EventState event) {
        return (Tournament) event;
    }

    default PlayerPadel player(Participant participant) {
        return (PlayerPadel) participant;
    }

    default AmericanoRound roundReference(RoundState round) {
        return (AmericanoRound) round;
    }
}
