package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PlayerTelegramAccess implements PlayerTelegramDelivery.Access {
    private final PlayerTelegramProperties properties;

    @Override
    public boolean pilot() {
        return properties.pilotEnabled();
    }

    @Override
    public boolean allowsPlayer(Long playerId) {
        return properties.enabled() && playerId != null && playerId > 0
                && (!pilot() || playerId.equals(properties.pilotPlayerId()));
    }

    @Override
    public boolean allowsEvent(Long tournamentId) {
        return properties.enabled() && tournamentId != null && tournamentId > 0
                && (!pilot() || tournamentId.equals(properties.pilotTournamentId()));
    }
}
