package com.padle.core.padelcoreservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Configuration;

import java.util.Objects;

@ConfigurationProperties("telegram.players.booking.early-price")
public record PlayerTelegramEarlyPriceProperties(@DefaultValue("false") boolean enabled,
                                                 @DefaultValue("true") boolean pilotEnabled,
                                                 Long pilotPlayerId) {
    public boolean allows(long playerId) {
        return enabled && playerId > 0 && (!pilotEnabled || Objects.equals(pilotPlayerId, playerId));
    }

    @Configuration
    @EnableConfigurationProperties(PlayerTelegramEarlyPriceProperties.class)
    static class Registration { }
}
