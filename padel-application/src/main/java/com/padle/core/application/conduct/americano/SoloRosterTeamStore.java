package com.padle.core.application.conduct.americano;

import java.time.LocalDateTime;
import java.util.List;

/** Состав команд и сведения о матчах для административного управления заявками. */
public interface SoloRosterTeamStore {
    List<Team> teams(long tournamentId);

    List<Match> matches(long tournamentId);

    boolean hasLockedRound(long tournamentId);

    int nextTeamNumber(long tournamentId);

    void deleteTeams(List<Long> teamIds);

    void savePair(Pair pair);

    void updateState(long teamId, State state);

    record Team(Long id, Long player1Id, Long player2Id, String player2Name, Boolean attended, LocalDateTime readyAt,
                AmericanoPlayerStatus status, Integer matchesPlayed, Integer totalScore, LocalDateTime waitingStoppedAt) {}

    record Match(Long id, Long team1Id, Long team2Id, List<Long> playerIds, AmericanoRoundStatus status,
                 LocalDateTime updatedAt, boolean started) {}

    record Pair(Long teamId, long tournamentId, long player1Id, long player2Id, int newTeamNumber, State state) {}

    record State(boolean paid, Boolean attended, LocalDateTime readyAt) {}
}
