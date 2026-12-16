package com.padle.core.web.testtournament;

import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;

public interface TestRegistrationCancellation {
    void cancel(long tournamentId, long playerId, @Nullable String comment, @Nullable Authentication authentication);

    final class Rejected extends RuntimeException {
        public Rejected(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
