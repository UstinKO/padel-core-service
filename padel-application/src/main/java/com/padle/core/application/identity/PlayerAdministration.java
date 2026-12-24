package com.padle.core.application.identity;

import com.padle.core.application.tournament.Nivel;

public interface PlayerAdministration {
    boolean hasRegistration(long playerId);

    void delete(long playerId);

    final class DeleteConflict extends RuntimeException {
        public DeleteConflict(Throwable cause) { super(cause); }
    }

    boolean rename(long playerId, String firstName, String lastName);

    void setSide(long playerId, PlayingSide side);

    boolean setLevel(long playerId, Nivel level);

    boolean lockHistoricalNameAndCheckExists(String name);
}
