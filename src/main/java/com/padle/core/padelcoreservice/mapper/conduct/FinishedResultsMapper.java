package com.padle.core.padelcoreservice.mapper.conduct;

import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.Match;
import com.padle.core.padelcoreservice.dto.conduct.FinishedResults.Team;
import com.padle.core.persistence.conduct.americano.AmericanoMatch;
import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.persistence.conduct.kingofcourt.KingOfCourtCourt;
import com.padle.core.persistence.identity.PlayerPadel;
import org.mapstruct.Mapper;
import org.mapstruct.Context;
import org.mapstruct.Mapping;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Mapper(componentModel = "spring", imports = Objects.class)
public interface FinishedResultsMapper {
    @Mapping(target = "name", expression = "java(\"№\" + team.getTeamNumber() + \" \" + team.getDisplayName())")
    Team team(AmericanoTeam team);

    @Mapping(target = "id", source = "result.id")
    @Mapping(target = "round", source = "round.roundNumber")
    @Mapping(target = "stage", constant = "KING")
    @Mapping(target = "court", source = "courtNumber")
    @Mapping(target = "firstTeamId", ignore = true)
    @Mapping(target = "secondTeamId", ignore = true)
    @Mapping(target = "firstName", expression = "java(names(court.getResult().getWinner1(), court.getResult().getWinner2()))")
    @Mapping(target = "secondName", expression = "java(names(court.getResult().getLoser1(), court.getResult().getLoser2()))")
    @Mapping(target = "firstScore", source = "result.winnersScore")
    @Mapping(target = "secondScore", source = "result.losersScore")
    Match king(KingOfCourtCourt court);

    @Mapping(target = "id", source = "match.id")
    @Mapping(target = "round", source = "match.round.roundNumber")
    @Mapping(target = "stage", expression = "java(match.getPlayoffStage() == null ? Objects.toString(match.getRound().getPhase(), \"ROUND_ROBIN\") : match.getPlayoffStage().name())")
    @Mapping(target = "court", source = "match.courtNumber")
    @Mapping(target = "firstTeamId", source = "match.team1Id")
    @Mapping(target = "secondTeamId", source = "match.team2Id")
    @Mapping(target = "firstName", expression = "java(teamNames.getOrDefault(match.getTeam1Id(), names(match.getTeam1Player1(), match.getTeam1Player2())))")
    @Mapping(target = "secondName", expression = "java(teamNames.getOrDefault(match.getTeam2Id(), names(match.getTeam2Player1(), match.getTeam2Player2())))")
    @Mapping(target = "firstScore", expression = "java(playoff ? match.getTeam1Games() : match.getTeam1Score())")
    @Mapping(target = "secondScore", expression = "java(playoff ? match.getTeam2Games() : match.getTeam2Score())")
    Match americano(AmericanoMatch match, boolean playoff, @Context Map<Long, String> teamNames);

    default String names(PlayerPadel first, PlayerPadel second) {
        return Stream.of(first, second).filter(Objects::nonNull).map(PlayerPadel::getNombreCompleto)
                .collect(Collectors.joining(" / "));
    }
}
