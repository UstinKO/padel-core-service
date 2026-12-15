package com.padle.core.web.admin;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.security.core.Authentication;

import java.util.Locale;

public interface AdminRosterMoves {
    Result move(long tournamentId, long playerId, Destination destination, Authentication authentication);

    Result pair(long tournamentId, long firstId, long secondId, Authentication authentication, Locale locale);

    enum Destination { MAIN, WAITLIST }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Result(boolean success, String message) {}
}
