package com.padle.core.application.registration;

import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Configuration;
import com.padle.core.application.registration.CanchaBookingPricing.Offer;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;
import com.padle.core.application.registration.CanchaBookingPricing.Rejected;
import com.padle.core.application.registration.CanchaBookingPricing.Tariff;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static com.padle.core.application.registration.CanchaBookingPricing.*;
import static org.assertj.core.api.Assertions.*;

class CanchaBookingPricingTest {
    private static final Instant START = Instant.parse("2026-12-20T16:00:00Z");
    private static final Instant DEADLINE = START.minus(Duration.ofHours(48));

    @Test
    void bothTariffsUseTenPercentWithInclusiveDeadline() {
        var config = configuration(true);
        assertThat(calculate(config, THREE_HOURS, Channel.TELEGRAM, START, DEADLINE, true).finalAmount())
                .isEqualByComparingTo("27000");
        assertThat(calculate(config, FIVE_HOURS, Channel.TELEGRAM, START, DEADLINE, true).finalAmount())
                .isEqualByComparingTo("36000");
        assertThat(calculate(config, FIVE_HOURS, Channel.TELEGRAM, START, DEADLINE.plusNanos(1), true).finalAmount())
                .isEqualByComparingTo("40000");
    }

    @Test
    void websiteUnknownChannelAndDisabledOfferDoNotReceiveDiscount() {
        for (var channel : List.of(Channel.WEB, Channel.ORGANIZER, Channel.UNKNOWN)) {
            assertThat(calculate(configuration(true), THREE_HOURS, channel, START, DEADLINE.minusSeconds(1), true).earlyBooking()).isFalse();
        }
        assertThat(calculate(configuration(false), THREE_HOURS, Channel.TELEGRAM, START, DEADLINE.minusSeconds(1), true).finalAmount())
                .isEqualByComparingTo("30000");
    }

    @Test
    void absoluteDeadlineAndSelectedTariffsAreRespected() {
        var offer = new Offer(true, new BigDecimal("10"), null, DEADLINE.minusSeconds(1),
                Set.of(Channel.TELEGRAM), Set.of(THREE_HOURS));
        var config = new Configuration(2, standardTariffs(), offer);
        assertThat(calculate(config, THREE_HOURS, Channel.TELEGRAM, START, DEADLINE, true).earlyBooking()).isFalse();
        assertThat(calculate(config, FIVE_HOURS, Channel.TELEGRAM, START, DEADLINE.minusSeconds(2), true).earlyBooking()).isFalse();
        var webOffer = new Offer(true, BigDecimal.TEN, null, DEADLINE,
                Set.of(Channel.WEB), Set.of(FIVE_HOURS));
        var webConfig = new Configuration(3, standardTariffs(), webOffer);
        for (var moment : List.of(DEADLINE.minusNanos(1), DEADLINE)) {
            assertThat(calculate(webConfig, FIVE_HOURS, Channel.WEB, START, moment, true).finalAmount())
                    .isEqualByComparingTo("36000");
        }
        assertThat(calculate(webConfig, FIVE_HOURS, Channel.WEB, START, DEADLINE.plusNanos(1), true).finalAmount())
                .isEqualByComparingTo("40000");
        assertThat(calculate(webConfig, THREE_HOURS, Channel.WEB, START, DEADLINE, true).finalAmount())
                .isEqualByComparingTo("30000");
        assertThat(calculate(webConfig, FIVE_HOURS, Channel.TELEGRAM, START, DEADLINE, true).finalAmount())
                .isEqualByComparingTo("40000");
    }

    @Test
    void moneyRoundsTheDiscountOnceAndInvalidAmountsAreRejected() {
        var tariff = new Tariff(THREE_HOURS, 180, new BigDecimal("123.45"), "ARS", true);
        var offer = new Offer(true, new BigDecimal("10"), 48, null, Set.of(Channel.TELEGRAM), Set.of(THREE_HOURS));
        var price = calculate(new Configuration(1, List.of(tariff), offer), THREE_HOURS, Channel.TELEGRAM, START, DEADLINE, true);
        assertThat(price.discountAmount()).isEqualByComparingTo("12.35");
        assertThat(price.finalAmount()).isEqualByComparingTo("111.10");
        assertThatThrownBy(() -> new Tariff(THREE_HOURS, 180, new BigDecimal("1.001"), "ARS", true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Offer(true, BigDecimal.TEN, 48, DEADLINE, Set.of(Channel.TELEGRAM), Set.of(THREE_HOURS)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void changedPriceRevisionDeadlineOrExpiredReviewRequiresNewConsent() {
        var price = calculate(configuration(true), THREE_HOURS, Channel.TELEGRAM, START, DEADLINE.minusSeconds(60), true);
        var quote = new Quote(1, Channel.TELEGRAM, price, DEADLINE.minusSeconds(60));
        quote.requireCurrent(price, DEADLINE);
        assertThatThrownBy(() -> quote.requireCurrent(price, DEADLINE.plus(Duration.ofMinutes(15))))
                .isInstanceOf(Rejected.class);
        var changed = calculate(configuration(false), THREE_HOURS, Channel.TELEGRAM, START, DEADLINE, true);
        assertThatThrownBy(() -> quote.requireCurrent(changed, DEADLINE)).isInstanceOf(Rejected.class);
        var expired = calculate(configuration(true), THREE_HOURS, Channel.TELEGRAM, START, DEADLINE.plusNanos(1), true);
        assertThatThrownBy(() -> quote.requireCurrent(expired, DEADLINE.plusNanos(1))).isInstanceOf(Rejected.class);
        assertThatThrownBy(() -> quote.requireCurrent(price, DEADLINE.minusSeconds(61))).isInstanceOf(Rejected.class);
    }

    @Test
    void inactiveTariffIsBlockedForNewPlayersButRetainedForExistingReserve() {
        var tariffs = List.of(new Tariff(THREE_HOURS, 180, new BigDecimal("30000"), "ARS", false), standardTariffs().get(1));
        var config = new Configuration(2, tariffs, Offer.disabled());
        assertThatThrownBy(() -> calculate(config, THREE_HOURS, Channel.TELEGRAM, START, DEADLINE, true))
                .isInstanceOf(Rejected.class);
        assertThat(calculate(config, THREE_HOURS, Channel.TELEGRAM, START, DEADLINE, false).finalAmount())
                .isEqualByComparingTo("30000");
    }

    private Configuration configuration(boolean enabled) {
        return new Configuration(1, standardTariffs(), new Offer(enabled, BigDecimal.TEN, 48, null,
                Set.of(Channel.TELEGRAM), Set.of(THREE_HOURS, FIVE_HOURS)));
    }
}
