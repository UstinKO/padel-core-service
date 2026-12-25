package com.padle.core.web.admin;

import com.padle.core.application.tournament.TournamentAccessContext;
import com.padle.core.padelcoreservice.model.Owner;

public interface AdminTournamentAccess {
    void assertCanManage(Owner owner, TournamentAccessContext tournament);

    void assertCanManageTournament(Owner owner, Long tournamentId);

    boolean canManage(Owner owner, Long tournamentOwnerId, Long tournamentClubId);

    void assertCanManageKing(Owner owner, Long kingId);

    Long assertCanManageAmericanoMatch(Owner owner, Long matchId);

    void assertCanManageAmericanoTeam(Owner owner, Long teamId);
}
