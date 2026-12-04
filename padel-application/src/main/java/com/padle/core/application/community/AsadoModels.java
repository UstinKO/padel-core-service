package com.padle.core.application.community;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public final class AsadoModels {
    private AsadoModels() {}

    public enum PaymentMethod { TRANSFER, ON_SITE }
    public enum Action { REGISTER, UPDATE, CANCEL, PAYMENT }

    public record Settings(long tournamentId, BigDecimal unitPrice, boolean registrationOpen) {
        public Settings {
            if (tournamentId < 1 || unitPrice == null || unitPrice.signum() <= 0 || unitPrice.scale() > 2) {
                throw new IllegalArgumentException("Invalid asado settings");
            }
        }
    }

    public record Signup(long tournamentId, long playerId, String name, String telegram,
                         int people, PaymentMethod paymentMethod, BigDecimal unitPrice,
                         BigDecimal amountPaid, boolean active, long version, Instant updatedAt) {
        public BigDecimal total() {
            return active ? unitPrice.multiply(BigDecimal.valueOf(people)) : BigDecimal.ZERO;
        }
        public BigDecimal outstanding() { return total().subtract(amountPaid).max(BigDecimal.ZERO); }
        public BigDecimal overpaid() { return amountPaid.subtract(total()).max(BigDecimal.ZERO); }
        public String telegramUrl() { return "https://t.me/" + telegram.substring(1); }
    }

    public record Input(String telegram, int people, PaymentMethod paymentMethod, long version) {}
    public record Overview(Settings settings, Optional<Signup> signup) {}
    public record Totals(long people, BigDecimal total, BigDecimal received,
                         BigDecimal outstanding, BigDecimal overpaid) {}
    public record Register(List<Signup> signups, Totals totals) {}
}
