package com.padle.core.web.registration;

public interface ReserveActions {
    void confirmReserveStillActive(String token);

    Preview previewReserveCancellation(String token);

    void cancelReserveByToken(String token);

    record Preview(String playerName, String tournamentName, String tournamentDate, String clubName) {
    }

    final class Rejected extends RuntimeException {
        public Rejected(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
