package com.padle.core.web.testtournament;

import org.jspecify.annotations.Nullable;

public interface TestRegistrationFeedback {
    String message(String code);

    String reportFailure(long tournamentId, Throwable cause, @Nullable String sqlState);
}
