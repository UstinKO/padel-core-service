package com.padle.core.application.conduct.bracket;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/** Матчи классической сетки для проверки доступа и состава участников. */
public interface BracketMatchLookup {
    Optional<Long> findTournamentId(Long matchId);

    List<Participants> findParticipantsByTournamentId(Long tournamentId);

    record Participants(Long id, Long player1Id, Long player2Id, Long player3Id, Long player4Id) {
        public boolean includesAny(Collection<Long> playerIds) {
            return Stream.of(player1Id, player2Id, player3Id, player4Id)
                    .filter(Objects::nonNull)
                    .anyMatch(playerIds::contains);
        }
    }
}
