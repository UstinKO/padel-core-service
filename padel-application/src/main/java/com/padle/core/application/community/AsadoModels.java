package com.padle.core.application.community;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public final class AsadoModels {
    private AsadoModels() {}

    public enum PaymentMethod { TRANSFER, ON_SITE }
    public enum Action { REGISTER, UPDATE, CANCEL, PAYMENT }

    public record Settings(long tournamentId, BigDecimal unitPrice, boolean registrationOpen, BigDecimal standardUnitPrice) {
        public Settings(long tournamentId, BigDecimal unitPrice, boolean registrationOpen) {
            this(tournamentId, unitPrice, registrationOpen, new BigDecimal("33000.00"));
        }
        public Settings {
            if (tournamentId < 1 || unitPrice == null || unitPrice.signum() <= 0 || unitPrice.scale() > 2
                    || standardUnitPrice == null || standardUnitPrice.signum() <= 0 || standardUnitPrice.scale() > 2) {
                throw new IllegalArgumentException("Invalid asado settings");
            }
        }
    }

    public record Signup(long tournamentId, long playerId, String name, String telegram,
                         int people, PaymentMethod paymentMethod, BigDecimal unitPrice,
                         BigDecimal amountPaid, boolean active, long version, Instant updatedAt,
                         int standardPortions, BigDecimal standardUnitPrice) {
        public Signup(long tournamentId, long playerId, String name, String telegram,
                      int people, PaymentMethod paymentMethod, BigDecimal unitPrice,
                      BigDecimal amountPaid, boolean active, long version, Instant updatedAt) {
            this(tournamentId, playerId, name, telegram, people, paymentMethod, unitPrice,
                    amountPaid, active, version, updatedAt, 0, new BigDecimal("33000.00"));
        }
        public int smallPortions() { return people - standardPortions; }
        public long meatGrams() { return smallPortions() * 250L + standardPortions * 500L; }
        public BigDecimal total() {
            return active ? unitPrice.multiply(BigDecimal.valueOf(smallPortions()))
                    .add(standardUnitPrice.multiply(BigDecimal.valueOf(standardPortions))) : BigDecimal.ZERO;
        }
        public BigDecimal outstanding() { return total().subtract(amountPaid).max(BigDecimal.ZERO); }
        public BigDecimal overpaid() { return amountPaid.subtract(total()).max(BigDecimal.ZERO); }
        public String telegramUrl() { return "https://t.me/" + telegram.substring(1); }
    }

    public record Input(String telegram, Integer people, PaymentMethod paymentMethod, long version,
                        Integer smallPortions, Integer standardPortions) {
        public Input(String telegram, int people, PaymentMethod paymentMethod, long version) {
            this(telegram, people, paymentMethod, version, null, null);
        }
    }
    public record Overview(Settings settings, Optional<Signup> signup) {}
    public record Totals(long people, BigDecimal total, BigDecimal received,
                         BigDecimal outstanding, BigDecimal overpaid, long smallPortions,
                         long standardPortions, long meatGrams) {}
    public record Register(List<Signup> signups, Totals totals) {}
}
