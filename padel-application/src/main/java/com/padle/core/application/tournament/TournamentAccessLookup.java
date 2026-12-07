package com.padle.core.application.tournament;

import java.util.Optional;

public interface TournamentAccessLookup {
    Optional<TournamentAccessContext> findTournament(Long tournamentId);

    Optional<TournamentAccessContext> findKing(Long kingId);

    Optional<TournamentAccessContext> findKingRound(Long roundId);

    Optional<TournamentAccessContext> findKingResult(Long resultId);

    Optional<TournamentAccessContext> findAmericanoRound(Long roundId);

    Optional<TournamentAccessContext> findAmericanoMatch(Long matchId);

    Optional<TournamentAccessContext> findAmericanoTeam(Long teamId);
}
