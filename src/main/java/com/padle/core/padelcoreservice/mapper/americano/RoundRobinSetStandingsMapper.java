package com.padle.core.padelcoreservice.mapper.americano;

import com.padle.core.application.roundrobin.RoundRobinStorage.Match;
import com.padle.core.application.roundrobin.RoundRobinStorage.Team;
import com.padle.core.padelcoreservice.service.americano.RoundRobinSetStandingsEngine;
import com.padle.core.padelcoreservice.service.americano.RoundRobinStandings;
import org.mapstruct.Context;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;

import java.util.List;

@Mapper(unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface RoundRobinSetStandingsMapper {

    @Mapping(target = "index", source = "index")
    @Mapping(target = "id", source = "team.id")
    @Mapping(target = "number", source = "team.teamNumber")
    @Mapping(target = "wins", source = "team.matchesWon")
    @Mapping(target = "gameDifference", source = "team.gameDifference")
    RoundRobinSetStandingsEngine.Team toTeam(Team team, int index);

    @Mapping(target = "firstId", source = "team1Id")
    @Mapping(target = "secondId", source = "team2Id")
    @Mapping(target = "firstScore", source = "team1Score")
    @Mapping(target = "secondScore", source = "team2Score")
    RoundRobinSetStandingsEngine.Match toMatch(Match match);

    @Mapping(target = "team", source = "index", qualifiedByName = "originalTeam")
    RoundRobinStandings.Ranked toRanked(RoundRobinSetStandingsEngine.Ranked ranked,
                                       @Context List<Team> teams);

    @Named("originalTeam")
    default Team originalTeam(int index, @Context List<Team> teams) {
        return teams.get(index);
    }
}
