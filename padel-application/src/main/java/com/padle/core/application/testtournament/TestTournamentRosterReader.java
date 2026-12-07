package com.padle.core.application.testtournament;

import java.time.Instant;
import java.util.List;

public interface TestTournamentRosterReader {

    List<Player> activePlayers(long tournamentId);

    List<Registration> registrationsForDiagnostics(long tournamentId);

    record Player(long id, String name, String email, String phone, Integer position, String status,
                  Integer waitlistPosition, Instant registrationDate, boolean doubleRegistration) {}

    record Registration(long id, long playerId, String playerName, String status, Integer position,
                        Integer waitlistPosition, Instant registrationDate) {}

    class ReadFailure extends RuntimeException {
        public ReadFailure(Throwable cause) {
            super(cause.getMessage(), cause);
        }
    }
}
