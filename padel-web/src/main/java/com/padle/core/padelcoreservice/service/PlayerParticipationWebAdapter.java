package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PlayerParticipation.Decision;
import com.padle.core.application.registration.PlayerParticipation.RequestSummary;
import com.padle.core.application.registration.PlayerParticipation.Review;
import com.padle.core.padelcoreservice.dto.ParticipationDtos;
import com.padle.core.web.player.PlayerParticipationActions;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
class PlayerParticipationWebAdapter implements PlayerParticipationActions {
    private final TournamentParticipationService participation;
    private final PlayerService players;

    @Override
    public List<RequestSummary> requests(Authentication authentication) {
        return participation.list(players.authenticatedPlayerIdForTournament(authentication));
    }

    @Override
    public Review review(UUID id, Authentication authentication) {
        return participation.review(id, players.authenticatedPlayerIdForTournament(authentication), false);
    }

    @Override
    public Review answer(UUID id, Decision decision, Authentication authentication) {
        var serviceDecision = switch (decision) {
            case CONFIRM -> ParticipationDtos.Decision.CONFIRM;
            case DECLINE -> ParticipationDtos.Decision.DECLINE;
        };
        return participation.answer(id, players.authenticatedPlayerIdForTournament(authentication), serviceDecision, false);
    }

    @Override
    public void setReplacementSearch(long tournamentId, boolean enabled, Authentication authentication) {
        participation.setReplacementSearch(tournamentId, players.authenticatedPlayerIdForTournament(authentication), enabled);
    }
}
