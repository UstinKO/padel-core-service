package com.padle.core.padelcoreservice.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public final class PlayerEvents {
    private PlayerEvents() {}

    public record Withdrawal(@NotNull @PositiveOrZero Long version) {}
    public record ContactVisibility(@NotNull @PositiveOrZero Long version, @NotNull Boolean shareContacts) {}
}
