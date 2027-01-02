package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PlayerParticipation.Decision;
import com.padle.core.application.registration.PlayerParticipation.Review;
import com.padle.core.padelcoreservice.dto.ParticipationDtos;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.web.player.ParticipationLinkActions;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
class ParticipationLinkWebAdapter implements ParticipationLinkActions {
    private final TournamentParticipationService participation;
    private final PlayerService players;

    @Override
    public Review review(UUID id, Authentication authentication) {
        try {
            return participation.review(id, players.authenticatedPlayerIdForTournament(authentication), true);
        } catch (AccountException exception) {
            throw new Rejected(exception.getMessage(), exception);
        }
    }

    @Override
    public void answer(UUID id, Decision decision, Authentication authentication) {
        var serviceDecision = switch (decision) {
            case CONFIRM -> ParticipationDtos.Decision.CONFIRM;
            case DECLINE -> ParticipationDtos.Decision.DECLINE;
        };
        try {
            participation.answer(id, players.authenticatedPlayerIdForTournament(authentication), serviceDecision, true);
        } catch (AccountException exception) {
            throw new Rejected(exception.getMessage(), exception);
        }
    }
}
