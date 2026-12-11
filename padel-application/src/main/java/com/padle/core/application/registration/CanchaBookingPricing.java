package com.padle.core.application.registration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Серверные условия цены одной регистрации, независимо от способа оплаты. */
public final class CanchaBookingPricing {
    public static final String STANDARD = "STANDARD";
    public static final String THREE_HOURS = "THREE_HOURS";
    public static final String FIVE_HOURS = "FIVE_HOURS";
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private CanchaBookingPricing() { }

    public enum Channel { WEB, TELEGRAM, ORGANIZER, UNKNOWN }
    public enum Action { REGISTERED, OBSERVED, PROMOTED, MOVED_TO_RESERVE, PRICE_FIXED, CANCELLED }
    public enum Problem { SELECTION_REQUIRED, PRICE_CHANGED, UNAVAILABLE }

    public static final class Rejected extends RuntimeException {
        private final Problem problem;
        public Rejected(Problem problem) { super(problem.name()); this.problem = problem; }
        public Problem problem() { return problem; }
    }

    public record Tariff(String code, int durationMinutes, BigDecimal amount, String currency, boolean active) {
        public Tariff {
            if (code == null || !code.matches("[A-Z][A-Z0-9_]{0,31}") || durationMinutes < 0
                    || currency == null || !currency.matches("[A-Z]{3,10}")) {
                throw new IllegalArgumentException("Некорректный тариф");
            }
            amount = money(amount);
        }
    }

    public record Offer(boolean enabled, BigDecimal percentage, Integer hoursBefore, Instant endsAt,
                        Set<Channel> channels, Set<String> tariffCodes) {
        public Offer {
            Objects.requireNonNull(percentage);
            if (percentage.signum() < 0 || percentage.compareTo(HUNDRED) > 0 || percentage.scale() > 2
                    || (hoursBefore == null) == (endsAt == null) || hoursBefore != null && hoursBefore < 0) {
                throw new IllegalArgumentException("Некорректные условия ранней цены");
            }
            channels = Set.copyOf(channels);
            tariffCodes = Set.copyOf(tariffCodes);
            if (channels.contains(Channel.UNKNOWN) || enabled && (channels.isEmpty() || tariffCodes.isEmpty())) {
                throw new IllegalArgumentException("Не указан допустимый канал или тариф");
            }
            percentage = percentage.setScale(2, RoundingMode.UNNECESSARY);
        }

        public Instant deadline(Instant startsAt) {
            return endsAt == null ? startsAt.minus(Duration.ofHours(hoursBefore)) : endsAt;
        }

        public static Offer disabled() {
            return new Offer(false, new BigDecimal("10"), 48, null, Set.of(Channel.TELEGRAM),
                    Set.of(THREE_HOURS, FIVE_HOURS));
        }
    }

    public record Configuration(long revision, List<Tariff> tariffs, Offer offer) {
        public Configuration {
            tariffs = List.copyOf(tariffs);
            Objects.requireNonNull(offer);
            if (revision < 1 || tariffs.isEmpty() || tariffs.size() > 16
                    || tariffs.stream().map(Tariff::code).distinct().count() != tariffs.size()
                    || tariffs.stream().anyMatch(row -> STANDARD.equals(row.code()))
                    || !tariffs.stream().map(Tariff::code).toList().containsAll(offer.tariffCodes())) {
                throw new IllegalArgumentException("Некорректный набор тарифов");
            }
        }

        public Tariff tariff(String code, boolean newRegistration) {
            return tariffs.stream().filter(row -> row.code().equals(code))
                    .filter(row -> !newRegistration || row.active()).findFirst()
                    .orElseThrow(() -> new Rejected(Problem.UNAVAILABLE));
        }
    }

    public record Price(String tariffCode, int durationMinutes, BigDecimal standardAmount, String currency,
                        BigDecimal discountPercentage, BigDecimal discountAmount, BigDecimal finalAmount,
                        long configurationRevision, boolean earlyBooking, Instant offerDeadline) {
        public Price {
            if (tariffCode == null || !tariffCode.matches("[A-Z][A-Z0-9_]{0,31}") || durationMinutes < 0
                    || currency == null || !currency.matches("[A-Z]{3,10}")) {
                throw new IllegalArgumentException("Некорректный тариф снимка");
            }
            standardAmount = money(standardAmount);
            discountAmount = money(discountAmount);
            finalAmount = money(finalAmount);
            discountPercentage = Objects.requireNonNull(discountPercentage).setScale(2, RoundingMode.UNNECESSARY);
            if (standardAmount.subtract(discountAmount).compareTo(finalAmount) != 0 || configurationRevision < 0
                    || discountPercentage.signum() < 0 || discountPercentage.compareTo(HUNDRED) > 0
                    || !earlyBooking && (discountAmount.signum() != 0 || discountPercentage.signum() != 0)
                    || earlyBooking && (configurationRevision == 0 || offerDeadline == null)
                    || standardAmount.multiply(discountPercentage).divide(HUNDRED, 2, RoundingMode.HALF_UP)
                    .compareTo(discountAmount) != 0) {
                throw new IllegalArgumentException("Некорректный снимок цены");
            }
        }
    }

    public record Quote(long eventId, Channel channel, Price price, Instant reviewedAt) {
        public Quote {
            Objects.requireNonNull(price);
            Objects.requireNonNull(reviewedAt);
            Objects.requireNonNull(channel);
            if (eventId <= 0) { throw new IllegalArgumentException("Не указано мероприятие"); }
        }

        public void requireCurrent(Price current, Instant now) {
            var age = Duration.between(reviewedAt, now);
            if (age.isNegative() || age.compareTo(Duration.ofMinutes(15)) > 0 || !price.equals(current)) {
                throw new Rejected(Problem.PRICE_CHANGED);
            }
        }
    }

    public static List<Tariff> standardTariffs() {
        return List.of(new Tariff(THREE_HOURS, 180, new BigDecimal("30000"), "ARS", true),
                new Tariff(FIVE_HOURS, 300, new BigDecimal("40000"), "ARS", true));
    }

    public static Price calculate(Configuration configuration, String code, Channel channel,
                                  Instant startsAt, Instant now, boolean newRegistration) {
        var tariff = configuration.tariff(code, newRegistration);
        var offer = configuration.offer();
        var deadline = offer.deadline(startsAt);
        boolean early = offer.enabled() && offer.channels().contains(channel) && offer.tariffCodes().contains(code)
                && !now.isAfter(deadline) && now.isBefore(startsAt);
        var percentage = early ? offer.percentage() : BigDecimal.ZERO;
        var discount = tariff.amount().multiply(percentage).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        return new Price(code, tariff.durationMinutes(), tariff.amount(), tariff.currency(), percentage, discount,
                tariff.amount().subtract(discount), configuration.revision(), early, deadline);
    }

    public static Price standard(BigDecimal amount, String currency, int durationMinutes) {
        return new Price(STANDARD, durationMinutes, amount, currency, BigDecimal.ZERO, BigDecimal.ZERO,
                amount, 0, false, null);
    }

    private static BigDecimal money(BigDecimal value) {
        Objects.requireNonNull(value);
        if (value.signum() < 0 || value.scale() > 2 || value.compareTo(new BigDecimal("99999999.99")) > 0) {
            throw new IllegalArgumentException("Некорректная денежная сумма");
        }
        return value.setScale(2, RoundingMode.UNNECESSARY);
    }
}
