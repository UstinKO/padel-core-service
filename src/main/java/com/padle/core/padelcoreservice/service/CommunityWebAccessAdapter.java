package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.community.CommunityAccess;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.security.core.Authentication;

@Component
@RequiredArgsConstructor
class CommunityWebAccessAdapter implements CommunityAccess {
    private final AccountService accounts;
    private final TournamentAccessService access;

    @Override
    public long playerId(Authentication authentication) {
        return accounts.player(authentication).id();
    }

    @Override
    public void assertCanManageTournament(@Nullable Object principal, long tournamentId) {
        access.assertCanManageTournament(principal instanceof Owner owner ? owner : null, tournamentId);
    }

    @Override
    public long organizerId(@Nullable Object principal, long tournamentId) {
        assertCanManageTournament(principal, tournamentId);
        return ((Owner) principal).getId();
    }
}
