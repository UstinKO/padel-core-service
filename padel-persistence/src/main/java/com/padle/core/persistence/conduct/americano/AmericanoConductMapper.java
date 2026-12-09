package com.padle.core.persistence.conduct.americano;

import com.padle.core.application.conduct.americano.AmericanoConduct.MatchState;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerName;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerState;
import com.padle.core.application.conduct.americano.AmericanoConduct.RoundState;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerProfileMapper;
import org.mapstruct.BeanMapping;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", uses = PlayerProfileMapper.class,
        injectionStrategy = InjectionStrategy.CONSTRUCTOR, unmappedTargetPolicy = ReportingPolicy.ERROR)
interface AmericanoConductMapper {
    @Mapping(target = "tournamentId", source = "tournament.id")
    PlayerState player(AmericanoPlayer row);

    @Mapping(target = "tournamentId", source = "tournament.id")
    RoundState round(AmericanoRound row);

    @Mapping(target = "tournamentId", source = "tournament.id")
    @Mapping(target = "roundId", source = "round.id")
    @Mapping(target = "roundNumber", source = "round.roundNumber")
    @Mapping(target = "pointsPerMatch", source = "round.pointsPerMatch")
    MatchState match(AmericanoMatch row);

    PlayerName playerName(PlayerPadel player);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "initialPosition", source = "initialPosition")
    @Mapping(target = "currentPosition", source = "currentPosition")
    @Mapping(target = "status", source = "status")
    @Mapping(target = "totalScore", source = "totalScore")
    @Mapping(target = "matchesPlayed", source = "matchesPlayed")
    @Mapping(target = "matchesWon", source = "matchesWon")
    @Mapping(target = "matchesLost", source = "matchesLost")
    @Mapping(target = "matchesDrawn", source = "matchesDrawn")
    @Mapping(target = "pointsScored", source = "pointsScored")
    @Mapping(target = "pointsConceded", source = "pointsConceded")
    @Mapping(target = "byeCount", source = "byeCount")
    @Mapping(target = "lastByeRound", source = "lastByeRound")
    @Mapping(target = "uniquePartners", source = "uniquePartners")
    @Mapping(target = "uniqueOpponents", source = "uniqueOpponents")
    @Mapping(target = "droppedOutAt", source = "droppedOutAt")
    @Mapping(target = "droppedOutReason", source = "droppedOutReason")
    void updatePlayer(PlayerState player, @MappingTarget AmericanoPlayer row);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "status", source = "status")
    @Mapping(target = "pointsPerMatch", source = "pointsPerMatch")
    @Mapping(target = "startedAt", source = "startedAt")
    @Mapping(target = "completedAt", source = "completedAt")
    void updateRound(RoundState round, @MappingTarget AmericanoRound row);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "status", source = "status")
    @Mapping(target = "team1Score", source = "team1Score")
    @Mapping(target = "team2Score", source = "team2Score")
    @Mapping(target = "completedAt", source = "completedAt")
    void updateMatch(MatchState match, @MappingTarget AmericanoMatch row);
}
