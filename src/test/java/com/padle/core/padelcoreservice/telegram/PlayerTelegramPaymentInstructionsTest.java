package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Price;
import com.padle.core.application.registration.CanchaBookingStore;
import com.padle.core.application.registration.CanchaBookingStore.Cycle;
import com.padle.core.application.registration.Payments;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.PublicTournamentCatalog.Event;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.config.PlayerTelegramPaymentProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramPaymentProperties.Rate;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramBookingService.Outcome;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramBookingService.PricedResult;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramBookingService.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.context.support.ResourceBundleMessageSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerTelegramPaymentInstructionsTest {
    private final CanchaBookingStore prices = mock(CanchaBookingStore.class);
    private final Payments payments = mock(Payments.class);
    private final Event event = mock(Event.class);
    private PlayerTelegramMessages messages;
    private PlayerTelegramPaymentInstructions instructions;
    private static final Instant FIXED = Instant.parse("2026-01-01T12:00:00Z");
    private static final Locale RU = Locale.forLanguageTag("ru");

    @BeforeEach void setup() {
        var source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        messages = new PlayerTelegramMessages(source);
        instructions = new PlayerTelegramPaymentInstructions(properties(), prices, payments, messages);
        when(event.id()).thenReturn(10L);
        when(event.ownerId()).thenReturn(1L);
        when(event.tipo()).thenReturn(TournamentType.CANCHA_ABIERTA);
        when(event.modalidad()).thenReturn(Modalidad.INDIVIDUAL);
        when(payments.forRegistration(20)).thenReturn(List.of());
    }

    @ParameterizedTest
    @CsvSource({"THREE_HOURS,28500,true,17", "FIVE_HOURS,38000,true,22.5",
            "THREE_HOURS,30000,false,18", "FIVE_HOURS,40000,false,24"})
    void approvedUsdtAmountsComeFromTheFixedRegistrationPrice(String tariff, String ars, boolean early, String usdt) {
        var price = price(tariff, ars, early, "ARS");
        when(prices.cycle(20, 3)).thenReturn(Optional.of(cycle(price)));
        String text = instructions.afterBooking(result(Outcome.CREATED, RegistrationStatus.CONFIRMED), 42, RU).orElseThrow();
        assertThat(text).contains("fixture.alias", "Bybit ID: 000111", usdt.replace('.', ',') + " USDT", "после проверки")
                .contains("\nСумма:").doesNotContain("\\n");
        assertThat(text.replaceAll("[\\s\\p{Z}]+", "")).contains(ars + "ARS");
        verify(prices).cycle(20, 3);
        verifyNoMoreInteractions(prices);
        verify(payments).forRegistration(20);
        verifyNoMoreInteractions(payments);
    }

    @ParameterizedTest
    @CsvSource({"ru,Алиас", "es,Alias", "en,Alias"})
    void paymentTextUsesTheProfileLanguage(String language, String alias) {
        var locale = Locale.forLanguageTag(language);
        when(prices.cycle(20, 3)).thenReturn(Optional.of(cycle(price("FIVE_HOURS", "38000", true, "ARS"))));
        String text = instructions.afterBooking(result(Outcome.CREATED, RegistrationStatus.CONFIRMED), 42, locale).orElseThrow();
        assertThat(text).contains(alias + ": fixture.alias", (language.equals("en") ? "22.5" : "22,5") + " USDT");
    }

    @Test void unknownPriceDoesNotInventAnExchangeRate() {
        when(prices.cycle(20, 3)).thenReturn(Optional.of(cycle(price("FIVE_HOURS", "45000", false, "ARS"))));
        String text = instructions.afterBooking(result(Outcome.CREATED, RegistrationStatus.CONFIRMED), 42, RU).orElseThrow();
        assertThat(text).contains("fixture.alias").doesNotContain("USDT", "Bybit", "000111");
    }

    @Test void missingDefaultOrDifferentOrganizerAndPlayerAreClosed() {
        var defaults = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("telegram.players.booking.payment-instructions", PlayerTelegramPaymentProperties.class);
        assertThat(defaults.enabled()).isFalse();
        assertThat(defaults.pilotEnabled()).isTrue();
        assertThat(defaults.allows(1L, 42)).isFalse();
        assertThat(properties().allows(2L, 42)).isFalse();
        assertThat(properties().allows(1L, 7)).isFalse();
        assertThat(new PlayerTelegramPaymentProperties(true, true, null, 1L, "fixture", "111", List.of()).allows(1L, 42)).isFalse();
        assertThat(new PlayerTelegramPaymentProperties(true, false, null, null, "fixture", "111", List.of()).allows(1L, 42)).isFalse();
        assertThat(new PlayerTelegramPaymentProperties(true, false, null, 1L, " ", "111", List.of()).allows(1L, 42)).isFalse();
        assertThat(instructions.afterBooking(result(Outcome.CREATED, RegistrationStatus.CONFIRMED), 7, RU)).isEmpty();
        when(event.ownerId()).thenReturn(2L);
        assertThat(instructions.afterBooking(result(Outcome.CREATED, RegistrationStatus.CONFIRMED), 42, RU)).isEmpty();
        verifyNoInteractions(prices, payments);
    }

    @Test void reserveExistingAndFailedRegistrationsNeverAskForPayment() {
        for (var result : List.of(result(Outcome.CREATED, RegistrationStatus.WAITLIST),
                result(Outcome.EXISTING, RegistrationStatus.CONFIRMED), result(Outcome.CHANGED, RegistrationStatus.CANCELLED))) {
            assertThat(instructions.afterBooking(result, 42, RU)).isEmpty();
        }
        when(event.tipo()).thenReturn(TournamentType.AMERICANO_TEAMS);
        assertThat(instructions.afterBooking(result(Outcome.CREATED, RegistrationStatus.CONFIRMED), 42, RU)).isEmpty();
        verifyNoInteractions(prices, payments);
    }

    @Test void missingForeignCancelledUnfixedAndNonArsCyclesCannotShowDetails() {
        var p = price("THREE_HOURS", "30000", false, "ARS");
        var invalid = List.of(
                new Cycle(21, 3, 10, 42, FIXED, FIXED, Channel.TELEGRAM, RegistrationStatus.CONFIRMED, p, FIXED, null),
                new Cycle(20, 4, 10, 42, FIXED, FIXED, Channel.TELEGRAM, RegistrationStatus.CONFIRMED, p, FIXED, null),
                new Cycle(20, 3, 11, 42, FIXED, FIXED, Channel.TELEGRAM, RegistrationStatus.CONFIRMED, p, FIXED, null),
                new Cycle(20, 3, 10, 7, FIXED, FIXED, Channel.TELEGRAM, RegistrationStatus.CONFIRMED, p, FIXED, null),
                new Cycle(20, 3, 10, 42, FIXED, FIXED, Channel.WEB, RegistrationStatus.CONFIRMED, p, FIXED, null),
                new Cycle(20, 3, 10, 42, FIXED, FIXED, Channel.TELEGRAM, RegistrationStatus.WAITLIST, p, null, null),
                new Cycle(20, 3, 10, 42, FIXED, FIXED, Channel.TELEGRAM, RegistrationStatus.CONFIRMED, p, null, null),
                new Cycle(20, 3, 10, 42, FIXED, FIXED, Channel.TELEGRAM, RegistrationStatus.CONFIRMED, p, FIXED, FIXED),
                cycle(price("THREE_HOURS", "30000", false, "USD")));
        assertThat(instructions.afterBooking(result(Outcome.CREATED, RegistrationStatus.CONFIRMED), 42, RU)).isEmpty();
        for (var cycle : invalid) {
            when(prices.cycle(20, 3)).thenReturn(Optional.of(cycle));
            assertThat(instructions.afterBooking(result(Outcome.CREATED, RegistrationStatus.CONFIRMED), 42, RU)).isEmpty();
        }
        verifyNoInteractions(payments);
    }

    @Test void activePaidAndProcessingPaymentsDoNotPromptAnotherTransfer() {
        when(prices.cycle(20, 3)).thenReturn(Optional.of(cycle(price("THREE_HOURS", "30000", false, "ARS"))));
        for (var status : List.of(PaymentStatus.PAID, PaymentStatus.PROCESSING)) {
            var payment = new Payments.Entry(99L, 20L, 10L, "fixture", "fixture", null, true, null,
                    Payments.Details.builder().status(status).build());
            when(payments.forRegistration(20)).thenReturn(List.of(payment));
            assertThat(instructions.afterBooking(result(Outcome.CREATED, RegistrationStatus.CONFIRMED), 42, RU)).isEmpty();
        }
    }

    private PlayerTelegramPaymentProperties properties() {
        return new PlayerTelegramPaymentProperties(true, true, 42L, 1L, "fixture.alias", "000111", List.of(
                new Rate("THREE_HOURS", new BigDecimal("28500"), new BigDecimal("17"), true),
                new Rate("FIVE_HOURS", new BigDecimal("38000"), new BigDecimal("22.5"), true),
                new Rate("THREE_HOURS", new BigDecimal("30000"), new BigDecimal("18"), false),
                new Rate("FIVE_HOURS", new BigDecimal("40000"), new BigDecimal("24"), false)));
    }

    private PricedResult result(Outcome outcome, RegistrationStatus status) {
        return new PricedResult(new Result(outcome, event, status, null), 20, 3);
    }

    private Cycle cycle(Price price) {
        return new Cycle(20, 3, 10, 42, FIXED, FIXED.plusSeconds(3600), Channel.TELEGRAM,
                RegistrationStatus.CONFIRMED, price, FIXED, null);
    }

    private Price price(String tariff, String amount, boolean early, String currency) {
        var finalAmount = new BigDecimal(amount);
        var standard = early ? new BigDecimal(tariff.equals("THREE_HOURS") ? "30000" : "40000") : finalAmount;
        return new Price(tariff, tariff.equals("THREE_HOURS") ? 180 : 300, standard, currency,
                new BigDecimal(early ? "5" : "0"), standard.subtract(finalAmount), finalAmount, 1, early,
                early ? FIXED.minusSeconds(60) : null);
    }
}
