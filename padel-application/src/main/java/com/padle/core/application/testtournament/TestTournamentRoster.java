package com.padle.core.application.testtournament;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface TestTournamentRoster {

    Overview overview(List<Long> tournamentIds);

    Map<Long, Stats> stats(List<Long> tournamentIds);

    EnhancedStats enhancedStats(long tournamentId);

    Optional<NumberedBatch> registerNumbered(long tournamentId, int count, int startId);

    Optional<Batch> registerSelected(long tournamentId, List<Long> playerIds);

    Cleared clear(long tournamentId, int maxPlayerId);

    record Overview(Map<Long, Stats> stats, int availablePlayers) {}

    record Stats(@Nullable Integer totalRegistrations, @Nullable Integer waitlistCount,
                 @Nullable Integer confirmed, @Nullable Integer available, @Nullable Integer maxAllowed,
                 @Nullable Integer totalPlayers) {
        public static Stats empty() {
            return new Stats(null, null, null, null, null, null);
        }
    }

    record EnhancedStats(int totalPairs, int totalPlayers, int confirmedPlayers, int confirmedPairs) {}

    record TournamentInfo(long id, String name, @Nullable String category, int maxPlayers) {}

    record Registered(long playerId, int position, String timestamp) {}

    record Waitlisted(long playerId, int waitlistPosition, String timestamp) {}

    record Failed(long playerId, RuntimeException failure, boolean technical) {}

    record Batch(int alreadyRegistered, List<Registered> registered,
                 List<Waitlisted> waitlisted, List<Failed> failures, Stats stats) {}

    record NumberedBatch(TournamentInfo tournament, Batch batch) {}

    record Cleared(int count, Stats stats) {}

    final class StorageFailure extends RuntimeException {
        private final @Nullable String sqlState;

        public StorageFailure(Throwable cause, @Nullable String sqlState) {
            super(cause.getMessage(), cause);
            this.sqlState = sqlState;
        }

        public boolean linkedHistory() {
            return "23503".equals(sqlState);
        }

        public @Nullable String sqlState() {
            return sqlState;
        }
    }
}
