package com.padle.core.padelcoreservice.dto;

import com.padle.core.application.registration.CanchaBookingPricing.Price;
import com.padle.core.application.registration.RegistrationStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CanchaSiteBooking {
    private CanchaSiteBooking() { }

    public record View(boolean configured, boolean enabled, boolean familyHint, List<Price> tariffs,
                       List<SavedPrice> registrationPrices) { }
    public record Selection(@NotBlank @Pattern(regexp = "THREE_HOURS|FIVE_HOURS") String tariffCode) { }
    public record Confirmation(@NotNull UUID token) { }
    public record Review(UUID token, Instant expiresAt, Price price, RegistrationStatus status) { }
    public record SavedPrice(long eventId, long registrationId, long version, Price price, boolean preliminary) { }
    public record Confirmed(boolean success, RegistrationStatus status, Integer position,
                            Integer waitlistPosition, SavedPrice registrationPrice) { }
}
