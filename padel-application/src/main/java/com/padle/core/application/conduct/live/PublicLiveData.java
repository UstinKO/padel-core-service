package com.padle.core.application.conduct.live;

import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface PublicLiveData {
    Optional<Event> event(long eventId);

    boolean hasAmericanoPlayers(long eventId);

    boolean hasRoundsInPhase(long eventId, TournamentPhase phase);

    boolean hasRoundRobinRounds(long eventId);

    Optional<KingScoreboard> kingScoreboard(long eventId);

    Map<Long, MatchLinks> americanoMatchLinks(long eventId);

    record Event(Long id, String name, TournamentType type, Modalidad modality,
                 TournamentStatus status, boolean active, boolean showLevels) {}

    record KingScoreboard(Long id, Integer currentRound, Integer calibrationRounds,
                          Integer maxCourts, List<KingRound> rounds) {}

    record KingRound(Long id, Integer roundNumber, boolean completed, List<KingCourt> courts) {}

    record KingCourt(Long id, Integer courtNumber, List<KingPlayer> players, List<KingTeam> teams,
                     Optional<KingResult> result) {}

    record KingPlayer(Long id, String name) {}

    record KingTeam(Integer teamNumber, List<KingPlayer> players) {}

    record KingResult(List<KingPlayer> winners, List<KingPlayer> losers, Integer winnersScore,
                      Integer losersScore) {}

    record MatchLinks(Long nextMatchId, Integer nextMatchSlot, Boolean firstWinner) {}
}
