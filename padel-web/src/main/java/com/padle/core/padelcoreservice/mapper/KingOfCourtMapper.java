package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Court;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Event;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Player;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Result;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Run;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Stats;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Team;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.web.conduct.kingofcourt.CourtDTO;
import com.padle.core.web.conduct.kingofcourt.CourtResultDTO;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtInitializationDTO;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtStateDTO;
import com.padle.core.web.conduct.kingofcourt.MatchHistoryDTO;
import com.padle.core.web.conduct.kingofcourt.PlayerInfoDTO;
import com.padle.core.web.conduct.kingofcourt.PlayerStatsDTO;
import com.padle.core.web.conduct.kingofcourt.TeamDTO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

import java.util.Comparator;
import java.util.List;

@Mapper(componentModel = "spring")
public interface KingOfCourtMapper {

    KingOfCourtInitializationDTO toInitializationDTO(Run king);

    KingOfCourtInitializationDTO.TournamentReference toTournamentReference(Event tournament);

    @Mapping(target = "tournamentId", source = "tournament.id")
    @Mapping(target = "kingId", source = "id")
    @Mapping(target = "courts", ignore = true)
    @Mapping(target = "allResultsIn", ignore = true)
    @Mapping(target = "ranking", ignore = true)
    @Mapping(target = "history", ignore = true)
    @Mapping(target = "currentRoundId", ignore = true)
    @Mapping(target = "conductVersion", ignore = true)
    KingOfCourtStateDTO toStateDTO(Run king);

    @Mapping(target = "id", source = "court.id")
    @Mapping(target = "courtNumber", source = "court.courtNumber")
    @Mapping(target = "players", source = "court.players", qualifiedByName = "orderedCourtPlayers")
    @Mapping(target = "teams", source = "court.teams", qualifiedByName = "orderedCourtTeams")
    @Mapping(target = "result", source = "court.result")
    @Mapping(target = "hasResult", expression = "java(court.getResult() != null)")
    CourtDTO toCourtDTO(Court court);

    @Mapping(target = "id", source = "player.id")
    @Mapping(target = "name", source = "player.nombreCompleto")
    PlayerInfoDTO toPlayerInfoDTO(Player player);

    @Mapping(target = "teamNumber", source = "team.teamNumber")
    @Mapping(target = "players", expression = "java(java.util.List.of(toPlayerInfoDTO(team.player1()), toPlayerInfoDTO(team.player2())))")
    TeamDTO toTeamDTO(Team team);

    @Mapping(target = "id", source = "result.id")
    @Mapping(target = "winners", expression = "java(java.util.List.of(result.getWinner1().id(), result.getWinner2().id()))")
    @Mapping(target = "losers", expression = "java(java.util.List.of(result.getLoser1().id(), result.getLoser2().id()))")
    @Mapping(target = "winnersScore", source = "winnersScore")
    @Mapping(target = "losersScore", source = "losersScore")
    @Mapping(target = "winnerNames", expression = "java(java.util.List.of(result.getWinner1().nombreCompleto(), result.getWinner2().nombreCompleto()))")
    @Mapping(target = "loserNames", expression = "java(java.util.List.of(result.getLoser1().nombreCompleto(), result.getLoser2().nombreCompleto()))")
    CourtResultDTO toCourtResultDTO(Result result);

    @Mapping(target = "playerId", source = "stats.player.id")
    @Mapping(target = "playerName", source = "stats.player.nombreCompleto")
    @Mapping(target = "playerNivel", source = "player.nivelJugador", qualifiedByName = "displayLevel")
    @Mapping(target = "totalPoints", source = "stats.totalPoints")
    @Mapping(target = "bonusPoints", source = "stats.bonusPoints")
    @Mapping(target = "gamesPlayed", source = "stats.gamesPlayed")
    @Mapping(target = "wins", source = "stats.wins")
    @Mapping(target = "losses", source = "stats.losses")
    @Mapping(target = "rank", ignore = true)
    @Mapping(target = "matchPoints", ignore = true)
    @Mapping(target = "additionalPoints", ignore = true)
    @Mapping(source = "player.playingSide", target = "playerPlayingSide")
    PlayerStatsDTO toPlayerStatsDTO(Stats stats);

    @Mapping(target = "round", source = "result.court.round.roundNumber")
    @Mapping(target = "courtNumber", source = "result.court.courtNumber")
    @Mapping(target = "winners", expression = "java(java.util.List.of(result.getWinner1().nombreCompleto(), result.getWinner2().nombreCompleto()))")
    @Mapping(target = "losers", expression = "java(java.util.List.of(result.getLoser1().nombreCompleto(), result.getLoser2().nombreCompleto()))")
    @Mapping(target = "winnersScore", source = "winnersScore")
    @Mapping(target = "losersScore", source = "losersScore")
    @Mapping(target = "score", expression = "java(result.getWinnersScore() + \":\" + result.getLosersScore())")
    @Mapping(target = "formattedResult", expression = "java(formatMatchResult(result))")
    MatchHistoryDTO toMatchHistoryDTO(Result result);

    @Named("orderedCourtPlayers")
    default List<PlayerInfoDTO> orderedCourtPlayers(List<Player> players) {
        return players.stream().sorted(Comparator.comparing(Player::id)).map(this::toPlayerInfoDTO).toList();
    }

    @Named("orderedCourtTeams")
    default List<TeamDTO> orderedCourtTeams(List<Team> teams) {
        return teams.stream().sorted(Comparator.comparing(Team::teamNumber)).map(this::toTeamDTO).toList();
    }

    List<CourtDTO> mapCourts(List<Court> courts);

    @Named("displayLevel")
    default Nivel displayLevel(Nivel level) {
        return Nivel.orNullIfSinEspecificar(level);
    }

    @Named("formatMatchResult")
    default String formatMatchResult(Result result) {
        return String.format("%s & %s vs %s & %s: %d:%d",
                result.getWinner1().nombreCompleto(),
                result.getWinner2().nombreCompleto(),
                result.getLoser1().nombreCompleto(),
                result.getLoser2().nombreCompleto(),
                result.getWinnersScore(),
                result.getLosersScore()
        );
    }
}
