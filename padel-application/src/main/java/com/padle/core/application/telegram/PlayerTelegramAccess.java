package com.padle.core.application.telegram;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class PlayerTelegramAccess implements PlayerTelegramDelivery.Access {
    public interface Settings {
        boolean enabled();
        boolean pilotEnabled();
        Long pilotPlayerId();
        Long pilotTournamentId();
    }

    private final Settings properties;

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
