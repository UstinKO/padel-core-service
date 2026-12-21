package com.padle.core.web.player;

import com.padle.core.application.registration.PlayerParticipation.Decision;
import com.padle.core.application.registration.PlayerParticipation.Review;
import org.springframework.security.core.Authentication;

import java.util.UUID;

public interface ParticipationLinkActions {
    Review review(UUID id, Authentication authentication);

    void answer(UUID id, Decision decision, Authentication authentication);

    final class Rejected extends RuntimeException {
        public Rejected(String code, Throwable cause) {
            super(code, cause);
        }
    }
}
