package com.padle.core.padelcoreservice.config;

import com.padle.core.application.telegram.PlayerTelegramEventPayments;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Configuration;

@ConfigurationProperties("telegram.players.menu.payment")
public record PlayerTelegramEventPaymentProperties(@DefaultValue("false") boolean enabled,
        @DefaultValue("true") boolean pilotEnabled, Long pilotPlayerId) implements PlayerTelegramEventPayments.Settings {
    public boolean allows(long playerId) {
        return enabled && playerId > 0 && (!pilotEnabled || Objects.equals(pilotPlayerId, playerId));
    }

    @Configuration
    @EnableConfigurationProperties(PlayerTelegramEventPaymentProperties.class)
    static class Registration { }
}
