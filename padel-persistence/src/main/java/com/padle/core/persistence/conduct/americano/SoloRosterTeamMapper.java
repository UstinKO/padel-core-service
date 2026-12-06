package com.padle.core.persistence.conduct.americano;

import com.padle.core.application.conduct.americano.SoloRosterTeamStore.Match;
import com.padle.core.application.conduct.americano.SoloRosterTeamStore.Team;
import com.padle.core.persistence.identity.PlayerPadel;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface SoloRosterTeamMapper {
    @Mapping(target = "player1Id", source = "player1.id")
    @Mapping(target = "player2Id", source = "player2.id")
    Team snapshot(AmericanoTeam team);

    @Mapping(target = "playerIds", expression = "java(playerIds(match))")
    @Mapping(target = "started", expression = "java(match.getStartedAt() != null || match.getCompletedAt() != null || match.isCompleted())")
    Match snapshot(AmericanoMatch match);

    default List<Long> playerIds(AmericanoMatch match) {
        return Stream.of(match.getTeam1Player1(), match.getTeam1Player2(), match.getTeam2Player1(), match.getTeam2Player2())
                .filter(Objects::nonNull).map(PlayerPadel::getId).toList();
    }
}
