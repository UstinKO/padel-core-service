package com.padle.core.application.telegram;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongPredicate;

public interface PlayerTelegramRequests {
    record Request(UUID id, long userId, long chatId, OffsetDateTime expiresAt,
                   Long playerId, String locale, boolean completed) {}
    enum Failure { INVALID, CONFLICT }
    class RequestException extends RuntimeException {
        private final Failure failure;
        public RequestException(Failure failure) { this.failure = failure; }
        public Failure failure() { return failure; }
    }
    void issue(UUID id, long userId, String hash, OffsetDateTime expiry, String locale);
    Optional<Request> review(String hash);
    Request stage(String hash, long playerId, String locale, LongPredicate allowed);
    Optional<Long> complete(UUID id, long userId, LongPredicate allowed);
    void revoke(long userId);
}
