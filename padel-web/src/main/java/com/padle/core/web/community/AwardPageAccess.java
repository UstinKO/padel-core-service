package com.padle.core.web.community;

import org.jspecify.annotations.Nullable;

public interface AwardPageAccess {
    void assertCanManageTournament(@Nullable Object principal, long tournamentId);
}
