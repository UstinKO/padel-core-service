package com.padle.core.application.registration;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Журнал команд организатора над составом одного турнира. */
public interface SoloRosterOperations {
    Optional<Saved> find(long tournamentId, UUID requestId);

    void save(NewOperation operation);

    List<History> history(long tournamentId);

    enum Action {
        ADD, PAIR, REMOVE, REPLACE, WITHDRAW, REPORTED_EXIT, CANCEL_PAIR, REPORTED_PAIR, SPLIT;

        public boolean fullPair() {
            return switch (this) {
                case ADD, PAIR, REMOVE -> false;
                default -> true;
            };
        }

        public boolean cancelsPair() {
            return this == CANCEL_PAIR || this == REPORTED_PAIR;
        }
    }

    record Saved(String hash, String result) {}

    record NewOperation(long tournamentId, UUID requestId, long actorId, Action action, String hash,
                        String result, String before, String after) {}

    record History(UUID requestId, String action, Long actorId, LocalDateTime at, String before, String after) {}
}
