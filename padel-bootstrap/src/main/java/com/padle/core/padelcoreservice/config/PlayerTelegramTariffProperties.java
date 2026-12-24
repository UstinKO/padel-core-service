package com.padle.core.padelcoreservice.config;

import com.padle.core.application.telegram.PlayerTelegramTariffs;
import java.util.Objects;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Configuration;

@ConfigurationProperties("telegram.players.booking.tariffs")
public record PlayerTelegramTariffProperties(@DefaultValue("false") boolean enabled,
                                             @DefaultValue("true") boolean pilotEnabled,
                                             Long pilotPlayerId, Set<Long> familyEventIds) implements PlayerTelegramTariffs.Tariffs {
    public PlayerTelegramTariffProperties {
        familyEventIds = Set.copyOf(Objects.requireNonNullElse(familyEventIds, Set.of()));
    }

    public boolean allows(long playerId) {
        return enabled && playerId > 0 && (!pilotEnabled || Objects.equals(pilotPlayerId, playerId));
    }

    public boolean familyHintFor(long eventId) {
        return familyEventIds.contains(eventId);
    }

    @Configuration
    @EnableConfigurationProperties(PlayerTelegramTariffProperties.class)
    static class Registration { }
}
