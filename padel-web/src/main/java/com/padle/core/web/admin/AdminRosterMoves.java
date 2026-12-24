package com.padle.core.web.admin;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.padelcoreservice.model.Owner;
import org.springframework.security.core.Authentication;

import java.util.Locale;

public interface AdminRosterMoves {
    Result move(long tournamentId, long playerId, Destination destination, Authentication authentication);

    Result pair(long tournamentId, long firstId, long secondId, Authentication authentication, Locale locale);

    @FunctionalInterface
    interface Pairing {
        RegistrationStatus adminPairSoloPlayers(long tournamentId, long firstId, long secondId, Owner owner);
    }

    enum Destination { MAIN, WAITLIST }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    record Result(boolean success, String message) {}
}
