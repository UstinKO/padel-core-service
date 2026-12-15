package com.padle.core.web.conduct.kingofcourt;

import org.springframework.security.core.userdetails.UserDetails;

public interface KingOfCourtCommandActions {
    KingOfCourtInitializationDTO initialize(UserDetails principal, Long tournamentId, int maxCourts, int calibrationRounds);

    void saveResult(UserDetails principal, KingOfCourtMatchResultRequest request);

    void updateResult(UserDetails principal, Long resultId, KingOfCourtMatchResultRequest request);

    void nextRound(UserDetails principal, Long kingId);

    void finish(UserDetails principal, Long kingId);

    void updateYoutubeLink(UserDetails principal, Long kingId, String youtubeLink);

    void resetRound(UserDetails principal, Long roundId);

    final class Rejected extends RuntimeException {
        public Rejected(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
