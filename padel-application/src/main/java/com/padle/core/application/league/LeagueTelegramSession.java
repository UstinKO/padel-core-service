package com.padle.core.application.league;

import java.time.Instant;
import java.util.Optional;

public interface LeagueTelegramSession {
    Optional<SessionLaunch> start(String data, Instant now);

    Optional<Long> user(String token);

    record VerifiedUser(long id, String username) {}

    record SessionLaunch(VerifiedUser user, String token) {
        @Override
        public String toString() {
            return "SessionLaunch[token=redacted]";
        }
    }
}
