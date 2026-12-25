package com.padle.core.padelcoreservice.config;

import com.padle.core.application.registration.CanchaBookingPricing.Price;
import com.padle.core.application.telegram.PlayerTelegramPaymentInstructions;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Configuration;

@ConfigurationProperties("telegram.players.booking.payment-instructions")
public record PlayerTelegramPaymentProperties(@DefaultValue("false") boolean enabled,
        @DefaultValue("true") boolean pilotEnabled, Long pilotPlayerId, Long ownerId,
        String bankAlias, String bybitUid, List<Rate> rates) implements PlayerTelegramPaymentInstructions.Settings {
    public PlayerTelegramPaymentProperties {
        bankAlias = Objects.requireNonNullElse(bankAlias, "").strip();
        bybitUid = Objects.requireNonNullElse(bybitUid, "").strip();
        rates = List.copyOf(Objects.requireNonNullElse(rates, List.of()));
    }

    public boolean allows(Long eventOwnerId, long playerId) {
        return enabled && ownerId != null && ownerId > 0 && Objects.equals(ownerId, eventOwnerId)
                && playerId > 0 && (!pilotEnabled || Objects.equals(pilotPlayerId, playerId)) && !bankAlias.isBlank();
    }

    public Optional<BigDecimal> usdt(Price price) {
        if (bybitUid.isBlank() || !"ARS".equals(price.currency())) return Optional.empty();
        return rates.stream().filter(rate -> rate.matches(price)).map(Rate::usdt).findFirst();
    }

    public record Rate(String tariffCode, BigDecimal ars, BigDecimal usdt, boolean earlyBooking) {
        boolean matches(Price price) {
            return Objects.equals(tariffCode, price.tariffCode()) && ars != null && usdt != null
                    && ars.signum() > 0 && usdt.signum() > 0 && ars.compareTo(price.finalAmount()) == 0
                    && earlyBooking == price.earlyBooking();
        }
    }

    @Configuration
    @EnableConfigurationProperties(PlayerTelegramPaymentProperties.class)
    static class Registration { }
}
