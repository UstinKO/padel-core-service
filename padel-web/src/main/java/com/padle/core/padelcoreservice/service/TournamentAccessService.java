package com.padle.core.padelcoreservice.service;

import com.padle.core.web.admin.AdminTournamentAccess;

import com.padle.core.application.conduct.bracket.BracketMatchLookup;
import com.padle.core.application.tournament.TournamentAccessContext;
import com.padle.core.application.tournament.TournamentAccessLookup;
import com.padle.core.application.tournament.TournamentAdministration;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Проверка прав управляющего на турнир и смену его площадки. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TournamentAccessService implements AdminTournamentAccess {

    private static final String ACCESS_DENIED_MESSAGE = "No tienes permiso para gestionar este torneo";

    private final TournamentAccessLookup tournaments;
    private final ClubAccountService clubAccounts;
    private final BracketMatchLookup bracketMatches;

    public boolean canManage(Owner owner, Long tournamentOwnerId, Long tournamentClubId) {
        return TournamentAdministration.canManage(owner.getId(), owner.canViewAllTournaments(), tournamentOwnerId);
    }

    public void assertCanManage(Owner owner, TournamentAccessContext tournament) {
        if (!canManage(owner, tournament.ownerId(), tournament.clubId())) {
            throw new AccessDeniedException(ACCESS_DENIED_MESSAGE);
        }
    }

    public void assertCanManageAtClub(Owner owner, TournamentAccessContext tournament, Long clubId) {
        assertCanManage(owner, tournament);
        if (!Objects.equals(clubId, tournament.clubId())) {
            clubAccounts.assertCanCreateAt(owner, clubId);
        }
    }

    public void assertCanManageTournament(Owner owner, Long tournamentId) {
        TournamentAccessContext tournament = tournaments.findTournament(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found with id: " + tournamentId));
        assertCanManage(owner, tournament);
    }

    public void assertCanManageMatch(Owner owner, Long matchId) {
        Long tournamentId = bracketMatches.findTournamentId(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found with id: " + matchId));
        assertCanManageTournament(owner, tournamentId);
    }

    public void assertCanManageKing(Owner owner, Long kingId) {
        TournamentAccessContext tournament = tournaments.findKing(kingId)
                .orElseThrow(() -> new ResourceNotFoundException("King tournament not found with id: " + kingId));
        assertCanManage(owner, tournament);
    }

    public void assertCanManageKingRound(Owner owner, Long roundId) {
        TournamentAccessContext tournament = tournaments.findKingRound(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("King of Court round not found with id: " + roundId));
        assertCanManage(owner, tournament);
    }

    public void assertCanManageKingResult(Owner owner, Long resultId) {
        TournamentAccessContext tournament = tournaments.findKingResult(resultId)
                .orElseThrow(() -> new ResourceNotFoundException("King of Court result not found with id: " + resultId));
        assertCanManage(owner, tournament);
    }

    public void assertCanManageAmericanoRound(Owner owner, Long roundId) {
        TournamentAccessContext tournament = tournaments.findAmericanoRound(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found with id: " + roundId));
        assertCanManage(owner, tournament);
    }

    public Long assertCanManageAmericanoMatch(Owner owner, Long matchId) {
        TournamentAccessContext tournament = tournaments.findAmericanoMatch(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found with id: " + matchId));
        assertCanManage(owner, tournament);
        return tournament.tournamentId();
    }

    public void assertCanManageAmericanoTeam(Owner owner, Long teamId) {
        TournamentAccessContext tournament = tournaments.findAmericanoTeam(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team not found with id: " + teamId));
        assertCanManage(owner, tournament);
    }
}
