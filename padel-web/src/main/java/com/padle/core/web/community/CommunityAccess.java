package com.padle.core.web.community;

import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;

public interface CommunityAccess {
    long playerId(Authentication authentication);

    void assertCanManageTournament(@Nullable Object principal, long tournamentId);

    long organizerId(@Nullable Object principal, long tournamentId);
}
