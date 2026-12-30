package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.SoloRoster;
import com.padle.core.application.registration.SoloRoster.Board;
import com.padle.core.application.registration.SoloRoster.Command;
import com.padle.core.application.registration.SoloRoster.Found;
import com.padle.core.application.registration.SoloRoster.Preview;
import com.padle.core.application.registration.TournamentRegistrationException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.admin.AdminRosterMoves;
import com.padle.core.web.admin.AdminTournamentAccess;
import com.padle.core.web.admin.SoloRosterActions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

@Component
@RequiredArgsConstructor
@Slf4j
class AdminRosterWebAdapter implements AdminRosterMoves, SoloRosterActions {
    private final TournamentService tournaments;
    private final AdminTournamentAccess access;
    private final AdminRosterMoves.Pairing doubles;
    private final MessageSource messages;
    private final SoloRosterService soloRoster;

    @Override
    public AdminRosterMoves.Result move(long tournamentId, long playerId, Destination destination, Authentication authentication) {
        try {
            var owner = owner(authentication);
            access.assertCanManageTournament(owner, tournamentId);
            if (destination == Destination.WAITLIST) {
                tournaments.moveToWaitlist(tournamentId, playerId, owner);
                return new AdminRosterMoves.Result(true, "Jugador movido a la lista de espera");
            }
            tournaments.moveToMain(tournamentId, playerId, owner);
            return new AdminRosterMoves.Result(true, "Jugador movido al torneo principal");
        } catch (SecurityException | AccessDeniedException exception) {
            return new AdminRosterMoves.Result(false, exception.getMessage());
        } catch (RuntimeException exception) {
            log.error("Не удалось перевести игрока {} в турнире {}", playerId, tournamentId, exception);
            return new AdminRosterMoves.Result(false, exception.getMessage());
        }
    }

    @Override
    public AdminRosterMoves.Result pair(long tournamentId, long firstId, long secondId, Authentication authentication, Locale locale) {
        var owner = owner(authentication);
        access.assertCanManageTournament(owner, tournamentId);
        try {
            var status = doubles.adminPairSoloPlayers(tournamentId, firstId, secondId, owner);
            var key = status == RegistrationStatus.WAITLIST
                    ? "admin.tournaments.details.pair.success.reserve"
                    : "admin.tournaments.details.pair.success.main";
            return new AdminRosterMoves.Result(true, messages.getMessage(key, null, locale));
        } catch (TournamentRegistrationException exception) {
            return new AdminRosterMoves.Result(false, exception.getMessage());
        } catch (DataAccessException exception) {
            log.error("Не удалось объединить заявки в турнире {}", tournamentId, exception);
            return new AdminRosterMoves.Result(false, messages.getMessage("admin.tournaments.details.pair.failure", null, locale));
        }
    }

    @Override
    public Board board(long tournamentId, Authentication authentication) {
        return soloRoster.board(tournamentId, owner(authentication));
    }

    @Override
    public List<Found> search(long tournamentId, Authentication authentication, String query) {
        return soloRoster.search(tournamentId, owner(authentication), query);
    }

    @Override
    public Preview preview(long tournamentId, Authentication authentication, Command command) {
        return soloRoster.preview(tournamentId, owner(authentication), command);
    }

    @Override
    public SoloRoster.Result apply(long tournamentId, Authentication authentication, Command command) {
        var actor = owner(authentication);
        access.assertCanManageTournament(actor, tournamentId);
        return soloRoster.apply(tournamentId, actor, command);
    }

    private static Owner owner(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Owner owner)) {
            throw new AccessDeniedException("Forbidden");
        }
        return owner;
    }
}
