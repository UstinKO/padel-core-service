package com.padle.core.application.conduct.bracket;

import com.padle.core.application.tournament.TournamentType;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ClassicMatches {

    Optional<TournamentType> findTournamentType(Long tournamentId);

    List<ClassicMatchData> findByTournamentId(Long tournamentId);

    List<ClassicMatchData> findByPlayerId(Long playerId);

    Optional<ClassicMatchData> findByPosition(Long tournamentId, int round, int matchNumber);

    default Optional<ClassicMatchData> findNextMatch(ClassicMatchData match) {
        int nextRound = match.ronda() + 1;
        int nextMatchNumber = (int) Math.ceil(match.partidoNumero() / 2.0);
        return findByPosition(match.tournamentId(), nextRound, nextMatchNumber);
    }

    Optional<ClassicMatchData> findById(Long matchId);

    List<ClassicMatchData> findByStatus(MatchStatus status);

    List<ClassicMatchData> findUpcoming(int limit);

    void create(List<NewMatch> matches);

    ClassicMatchData saveResult(Long matchId, Result result);

    void updatePlayers(Long matchId, Long player1Id, Long player2Id);

    record NewMatch(Long tournamentId, int ronda, int partidoNumero, MatchType tipo, Long player1Id, Long player2Id) {
    }

    record Score(Integer set1Equipo1, Integer set1Equipo2, Integer set2Equipo1, Integer set2Equipo2,
                 Integer set3Equipo1, Integer set3Equipo2, Integer superSetEquipo1, Integer superSetEquipo2) {
    }

    record Result(Score score, Long ganadorId, Long perdedorId, int puntosEquipo1, int puntosEquipo2,
                  LocalDateTime fechaFin) {
    }
}
