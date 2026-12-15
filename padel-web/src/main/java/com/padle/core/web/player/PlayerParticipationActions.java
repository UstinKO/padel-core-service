package com.padle.core.web.player;

import com.padle.core.application.registration.PlayerParticipation.Decision;
import com.padle.core.application.registration.PlayerParticipation.RequestSummary;
import com.padle.core.application.registration.PlayerParticipation.Review;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.UUID;

public interface PlayerParticipationActions {
    List<RequestSummary> requests(Authentication authentication);

    Review review(UUID id, Authentication authentication);

    Review answer(UUID id, Decision decision, Authentication authentication);

    void setReplacementSearch(long tournamentId, boolean enabled, Authentication authentication);
}
