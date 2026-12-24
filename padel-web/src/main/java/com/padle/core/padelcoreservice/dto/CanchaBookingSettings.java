package com.padle.core.padelcoreservice.dto;

import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Price;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

public final class CanchaBookingSettings {
    private CanchaBookingSettings() { }

    public record Input(@Min(0) long revision, @NotNull Instant startsAt, @NotBlank @Size(max = 100) String timeZone,
                        @NotNull @Size(min = 2, max = 2) List<@NotNull @Valid Tariff> tariffs,
                        @NotNull @Valid Offer offer) { }

    public record Publication(@Min(1) long revision, @NotNull Instant startsAt,
                              @NotBlank @Size(max = 100) String timeZone) { }

    public record Tariff(@NotBlank String code,
                         @NotNull @DecimalMin("0") @DecimalMax("99999999.99") @Digits(integer = 8, fraction = 2) BigDecimal amount,
                         boolean active) { }

    public record Offer(boolean enabled,
                        @NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2) BigDecimal percentage,
                        @Min(0) @Max(8760) Integer hoursBefore, LocalDateTime endsAtLocal,
                        @NotNull Set<@NotNull Channel> channels, @NotNull Set<@NotBlank String> tariffCodes) { }

    public record View(long eventId, String eventName, String timeZone, boolean saved, long publishedRevision,
                       Input input, Instant deadline, Instant calculatedAt, List<Price> prices, List<Price> webPrices,
                       boolean publishAvailable) { }
}
