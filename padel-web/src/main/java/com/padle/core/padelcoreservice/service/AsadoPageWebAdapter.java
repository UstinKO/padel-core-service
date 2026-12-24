package com.padle.core.padelcoreservice.service;

import com.padle.core.application.community.AsadoService;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.community.AsadoPageAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class AsadoPageWebAdapter implements AsadoPageAccess {
    private final AsadoService asado;
    private final AccountService accounts;
    private final TournamentAccessService access;
    private final TournamentService tournaments;

    @Override
    public Participant participant(Authentication authentication) {
        var player = accounts.player(authentication);
        return new Participant(player.getNombreCompleto(), player.telegramUsername(), event(asado.settings().tournamentId()));
    }

    @Override
    public Event admin(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Owner owner)) {
            throw new AccessDeniedException("OWNER_REQUIRED");
        }
        var tournamentId = asado.settings().tournamentId();
        access.assertCanManageTournament(owner, tournamentId);
        return event(tournamentId);
    }

    private Event event(Long tournamentId) {
        return tournaments.getTournamentDtoById(tournamentId)
                .map(event -> new Event(event.getId(), event.getFechaInicio(), event.getClubNombre()))
                .orElseThrow(() -> new ResourceNotFoundException("Linked event not found"));
    }
}
