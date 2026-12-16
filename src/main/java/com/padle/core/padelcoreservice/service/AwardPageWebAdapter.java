package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.community.AwardPageAccess;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class AwardPageWebAdapter implements AwardPageAccess {
    private final TournamentAccessService access;

    @Override
    public void assertCanManageTournament(@Nullable Object principal, long tournamentId) {
        access.assertCanManageTournament(principal instanceof Owner owner ? owner : null, tournamentId);
    }
}
