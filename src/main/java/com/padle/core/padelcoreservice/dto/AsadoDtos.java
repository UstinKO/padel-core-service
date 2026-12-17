package com.padle.core.padelcoreservice.dto;

import com.padle.core.application.community.AsadoModels.PaymentMethod;
import com.padle.core.application.community.AsadoModels.Settings;
import com.padle.core.application.community.AsadoModels.Totals;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public final class AsadoDtos {
    private AsadoDtos() {}

    public record Save(@NotBlank @Size(max = 64) String telegram, @Min(1) Integer people,
                       @NotNull PaymentMethod paymentMethod, @Min(0) long version,
                       @Min(0) Integer smallPortions, @Min(0) Integer standardPortions) {}
    public record Cancel(@Min(1) long version) {}
    public record Payment(@NotNull @DecimalMin("0") @Digits(integer = 12, fraction = 2) BigDecimal amount,
                          @Min(1) long version) {}
    public record Signup(long tournamentId, long playerId, String name, String telegram, String telegramUrl,
                         int people, PaymentMethod paymentMethod, BigDecimal unitPrice, BigDecimal amountPaid,
                         BigDecimal total, BigDecimal outstanding, BigDecimal overpaid,
                         boolean active, long version, Instant updatedAt, int smallPortions, int standardPortions,
                         BigDecimal standardUnitPrice, long meatGrams) {}
    public record Overview(Settings settings, Optional<Signup> signup) {}
    public record Register(List<Signup> signups, Totals totals) {}
}
