package com.padle.core.application.elo;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface EloMatchHistory {
    record Match(long eventId, String title, LocalDate day, String category, String format,
                 long formatId, boolean finished, String finalOrder, Long qualificationId, boolean roundRobin,
                 long matchId, int batch, List<Long> playerIds, int left, int right, boolean verifiedFinal) {
        public Match {
            playerIds = List.copyOf(playerIds);
        }
    }

    List<Match> scoredMatches(LocalDate cutoff, Set<Long> managedIds);

    Map<Long, String> playerNames(Set<Long> playerIds);

    Set<Long> testTournamentIds();

    Set<Long> mixedPairTournamentIds();

    List<String> importedEvents();

    void lockImports();

    void saveImportedEvent(String key, String json, String actor);
}
