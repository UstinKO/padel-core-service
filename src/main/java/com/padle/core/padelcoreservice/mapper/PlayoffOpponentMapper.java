package com.padle.core.padelcoreservice.mapper;

import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources.Source;
import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources.Team;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.OpponentMatch;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.OpponentTeam;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface PlayoffOpponentMapper {
    @Mapping(target = "number", source = "teamNumber")
    @Mapping(target = "name", source = "displayName")
    Team team(OpponentTeam team);

    @Mapping(target = "matchId", source = "match.id")
    @Mapping(target = "number", source = "match.matchNumber")
    @Mapping(target = "stage", source = "match.playoffStage")
    @Mapping(target = "status", source = "match.status")
    @Mapping(target = "court", source = "match.courtNumber")
    @Mapping(target = "completed", source = "match.completed")
    @Mapping(target = "first", source = "first")
    @Mapping(target = "second", source = "second")
    @Mapping(target = "winnerTeamId", expression = "java(winner(match))")
    @Mapping(target = "firstGames", source = "match.team1Games")
    @Mapping(target = "secondGames", source = "match.team2Games")
    Source source(OpponentMatch match, Team first, Team second);

    default Long winner(OpponentMatch match) {
        var firstWon = match.getFirstWinner();
        return firstWon == null ? null : firstWon ? match.getTeam1Id() : match.getTeam2Id();
    }
}
