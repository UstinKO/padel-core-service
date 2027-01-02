package com.padle.core.web.testtournament;

import com.padle.core.padelcoreservice.model.Owner;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TestRegistrationCancellationWebAdapter implements TestRegistrationCancellation {
    public interface Removal {
        void remove(long tournamentId, long playerId, Owner owner, @Nullable String comment);
    }

    private final Removal tournaments;

    @Override
    public void cancel(long tournamentId, long playerId, @Nullable String comment,
                       @Nullable Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Owner owner)) {
            throw new AccessDeniedException("CANCELLATION_HISTORY_FORBIDDEN");
        }
        tournaments.remove(tournamentId, playerId, owner, comment);
    }
}
