package com.padle.core.padelcoreservice.controller.test;

import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.web.testtournament.TestRegistrationCancellation;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class TestRegistrationCancellationWebAdapter implements TestRegistrationCancellation {
    private final TournamentService tournaments;

    @Override
    public void cancel(long tournamentId, long playerId, @Nullable String comment,
                       @Nullable Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Owner owner)) {
            throw new AccessDeniedException("CANCELLATION_HISTORY_FORBIDDEN");
        }
        try {
            tournaments.adminRemovePlayerRegistration(tournamentId, playerId, owner, comment);
        } catch (TournamentRegistrationException exception) {
            throw new Rejected(exception.getMessage(), exception);
        }
    }
}
