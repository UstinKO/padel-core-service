package com.padle.core.persistence.conduct.americano;

import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerName;
import com.padle.core.application.roundrobin.RoundRobinStorage.Match;
import com.padle.core.application.roundrobin.RoundRobinStorage.Round;
import com.padle.core.application.roundrobin.RoundRobinStorage.Team;
import com.padle.core.persistence.identity.PlayerPadel;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface RoundRobinStorageMapper {
    PlayerName player(PlayerPadel value);

    @Mapping(target = "tournamentId", source = "tournament.id")
    Team team(AmericanoTeam value);

    @Mapping(target = "tournamentId", source = "tournament.id")
    @Mapping(target = "matches", ignore = true)
    Round round(AmericanoRound value);

    @Mapping(target = "tournamentId", source = "tournament.id")
    Match match(AmericanoMatch value);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "totalScore", source = "totalScore")
    @Mapping(target = "matchesPlayed", source = "matchesPlayed")
    @Mapping(target = "matchesWon", source = "matchesWon")
    @Mapping(target = "matchesLost", source = "matchesLost")
    @Mapping(target = "matchesDrawn", source = "matchesDrawn")
    @Mapping(target = "pointsScored", source = "pointsScored")
    @Mapping(target = "pointsConceded", source = "pointsConceded")
    @Mapping(target = "setsWon", source = "setsWon")
    @Mapping(target = "setsLost", source = "setsLost")
    @Mapping(target = "gamesWon", source = "gamesWon")
    @Mapping(target = "gamesLost", source = "gamesLost")
    void updateStatistics(Team source, @MappingTarget AmericanoTeam target);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "status", source = "status")
    @Mapping(target = "startedAt", source = "startedAt")
    @Mapping(target = "completedAt", source = "completedAt")
    void updateRound(Round source, @MappingTarget AmericanoRound target);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "status", source = "status")
    @Mapping(target = "startedAt", source = "startedAt")
    @Mapping(target = "completedAt", source = "completedAt")
    @Mapping(target = "team1Score", source = "team1Score")
    @Mapping(target = "team2Score", source = "team2Score")
    void updateMatch(Match source, @MappingTarget AmericanoMatch target);
}
