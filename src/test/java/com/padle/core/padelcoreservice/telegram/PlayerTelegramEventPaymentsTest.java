package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.receipts.ReceiptData;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Price;
import com.padle.core.application.registration.CanchaBookingStore;
import com.padle.core.application.registration.CanchaBookingStore.Cycle;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.Payments;
import com.padle.core.application.registration.PlayerEventOverview.Entry;
import com.padle.core.application.registration.PlayerEventOverview.Event;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.telegram.PlayerTelegramEventPayments;
import com.padle.core.application.telegram.PlayerTelegramPaymentInstructions;
import com.padle.core.application.telegram.PlayerTelegramTariffs;
import com.padle.core.application.tournament.*;
import com.padle.core.padelcoreservice.config.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.context.support.ResourceBundleMessageSource;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerTelegramEventPaymentsTest {
    private final CanchaBookingStore prices = mock(CanchaBookingStore.class);
    private final TournamentCardStore events = mock(TournamentCardStore.class);
    private final Payments payments = mock(Payments.class);
    private final ReceiptStorage receipts = mock(ReceiptStorage.class);
    private final Entry entry = mock(Entry.class);
    private final Event event = mock(Event.class);
    private final TournamentCard card = mock(TournamentCard.class);
    private static final Locale RU = Locale.forLanguageTag("ru");
    private static final Instant FIXED = Instant.parse("2026-01-01T12:00:00Z");
    private PlayerTelegramMessages messages;
    private PlayerTelegramEventPayments service;

    @BeforeEach void setup() {
        var source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        messages = new PlayerTelegramMessages(source);
        service = service(new PlayerTelegramEventPaymentProperties(true, true, 42L));
        when(entry.event()).thenReturn(event);
        when(entry.registrationId()).thenReturn(20L);
        when(entry.version()).thenReturn(3L);
        when(entry.registrationStatus()).thenReturn(RegistrationStatus.CONFIRMED);
        when(event.id()).thenReturn(10L);
        when(event.name()).thenReturn("Fixture event");
        when(event.type()).thenReturn(TournamentType.CANCHA_ABIERTA);
        when(event.modality()).thenReturn(Modalidad.INDIVIDUAL);
        when(event.status()).thenReturn(TournamentStatus.REGISTRO_ABIERTO);
        when(event.startsAt()).thenReturn(OffsetDateTime.parse("2030-01-01T13:00:00-03:00"));
        when(events.find(10L)).thenReturn(Optional.of(card));
        when(card.isActive()).thenReturn(true);
        when(card.ownerId()).thenReturn(1L);
        when(prices.cycle(20, 3)).thenReturn(Optional.of(cycle(price("FIVE_HOURS", "38000", true, "ARS"), Channel.TELEGRAM, RegistrationStatus.CONFIRMED)));
    }

    @ParameterizedTest
    @CsvSource({"THREE_HOURS,28500,true,17", "FIVE_HOURS,38000,true,22.5", "THREE_HOURS,30000,false,18", "FIVE_HOURS,40000,false,24"})
    void usesTheSavedPriceAndApprovedAmountsWithoutRepricing(String tariff, String ars, boolean early, String usdt) {
        when(prices.cycle(20, 3)).thenReturn(Optional.of(cycle(price(tariff, ars, early, "ARS"), Channel.TELEGRAM, RegistrationStatus.CONFIRMED)));
        var view = service.view(entry, 42, RU).orElseThrow();
        assertThat(view.text()).contains("Оплата и реквизиты", "fixture.alias", "Bybit ID: 000111", usdt.replace('.', ',') + " USDT");
        assertThat(view.text().replaceAll("[\\s\\p{Z}]+", "")).contains(ars + "ARS");
        assertThat(view.upload()).isTrue();
        verify(prices).cycle(20, 3);
        verifyNoMoreInteractions(prices);
        verify(payments).forRegistration(20);
        verifyNoMoreInteractions(payments);
        verify(receipts).list(10);
        verifyNoMoreInteractions(receipts);
    }

    @ParameterizedTest
    @CsvSource({"ru,Оплата и реквизиты,22.5", "es,Pago y datos,22.5", "en,Payment and details,22.5"})
    void webRegistrationsUseTheSameSavedPriceAndProfileLanguage(String language, String title, String usdt) {
        when(prices.cycle(20, 3)).thenReturn(Optional.of(cycle(price("FIVE_HOURS", "38000", true, "ARS"), Channel.WEB, RegistrationStatus.CONFIRMED)));
        var view = service.view(entry, 42, Locale.forLanguageTag(language)).orElseThrow();
        assertThat(view.text()).contains(title, (language.equals("en") ? usdt : usdt.replace('.', ',')) + " USDT");
    }

    @Test void unknownArsPriceDoesNotInventAUsdtAmount() {
        when(prices.cycle(20, 3)).thenReturn(Optional.of(cycle(price("FIVE_HOURS", "44000", false, "ARS"), Channel.WEB, RegistrationStatus.CONFIRMED)));
        assertThat(service.view(entry, 42, RU).orElseThrow().text()).contains("fixture.alias", "44000 ARS").doesNotContain("Bybit", "USDT", "000111");
    }

    @Test void reserveShowsNoRecipientsAndDoesNotRequestPayment() {
        when(entry.registrationStatus()).thenReturn(RegistrationStatus.WAITLIST);
        when(prices.cycle(20, 3)).thenReturn(Optional.of(cycle(price("FIVE_HOURS", "38000", true, "ARS"), Channel.TELEGRAM, RegistrationStatus.WAITLIST)));
        var view = service.view(entry, 42, RU).orElseThrow();
        assertThat(view.text()).contains("в резерве", "не нужно").doesNotContain("fixture.alias", "000111", "USDT");
        assertThat(view.upload()).isFalse();
        verifyNoInteractions(payments, receipts);
    }

    @ParameterizedTest
    @CsvSource({"PAID,подтверждена", "PROCESSING,на проверке"})
    void activePaymentSuppressesARepeatedPaymentInvitation(PaymentStatus status, String expected) {
        when(payments.forRegistration(20)).thenReturn(List.of(payment(status, true)));
        var view = service.view(entry, 42, RU).orElseThrow();
        assertThat(view.text()).contains(expected).doesNotContain("fixture.alias", "000111", "USDT");
        assertThat(view.upload()).isFalse();
    }

    @Test void pendingReceiptMustBelongToThisExactCycleAndPlayer() {
        when(receipts.list(10)).thenReturn(List.of(receipt(20, 3, 42, true, ReceiptData.State.PENDING)));
        var view = service.view(entry, 42, RU).orElseThrow();
        assertThat(view.text()).contains("на проверке").doesNotContain("fixture.alias", "USDT");
        assertThat(view.upload()).isFalse();
        when(receipts.list(10)).thenReturn(List.of(receipt(20, 2, 42, false, ReceiptData.State.PENDING),
                receipt(21, 3, 42, true, ReceiptData.State.PENDING), receipt(20, 3, 7, true, ReceiptData.State.PENDING),
                receipt(20, 3, 42, true, ReceiptData.State.REJECTED)));
        when(payments.forRegistration(20)).thenReturn(List.of(payment(PaymentStatus.PAID, false)));
        assertThat(service.view(entry, 42, RU).orElseThrow().text()).contains("fixture.alias", "USDT");
    }

    @Test void defaultAndPersonalScopeFailClosedIndependentlyOfExistingPaymentMessages() {
        var defaults = new Binder(new MapConfigurationPropertySource(Map.of())).bindOrCreate("telegram.players.menu.payment", PlayerTelegramEventPaymentProperties.class);
        assertThat(defaults.enabled()).isFalse();
        assertThat(defaults.pilotEnabled()).isTrue();
        assertThat(service(defaults).view(entry, 42, RU)).isEmpty();
        assertThat(service(new PlayerTelegramEventPaymentProperties(true, true, null)).view(entry, 42, RU)).isEmpty();
        assertThat(service.view(entry, 7, RU)).isEmpty();
        assertThat(new PlayerTelegramEventPaymentProperties(true, false, null).allows(7)).isTrue();
        verifyNoInteractions(events, prices, payments, receipts);
    }

    @Test void otherOrganizerAndInactiveOrUnsupportedEventsAreUnavailable() {
        when(card.ownerId()).thenReturn(2L);
        assertThat(service.view(entry, 42, RU)).isEmpty();
        when(card.ownerId()).thenReturn(1L);
        when(card.isActive()).thenReturn(false);
        assertThat(service.view(entry, 42, RU)).isEmpty();
        when(event.type()).thenReturn(TournamentType.AMERICANO_TEAMS);
        assertThat(service.view(entry, 42, RU)).isEmpty();
        when(event.type()).thenReturn(TournamentType.CANCHA_ABIERTA);
        when(event.status()).thenReturn(TournamentStatus.CANCELADO);
        assertThat(service.view(entry, 42, RU)).isEmpty();
        verifyNoInteractions(prices, payments, receipts);
    }

    @Test void foreignOldCancelledAndNonArsCyclesAreUnavailable() {
        var p = price("FIVE_HOURS", "38000", true, "ARS");
        var invalid = List.of(new Cycle(21, 3, 10, 42, FIXED, FIXED, Channel.WEB, RegistrationStatus.CONFIRMED, p, FIXED, null),
                new Cycle(20, 4, 10, 42, FIXED, FIXED, Channel.WEB, RegistrationStatus.CONFIRMED, p, FIXED, null),
                new Cycle(20, 3, 11, 42, FIXED, FIXED, Channel.WEB, RegistrationStatus.CONFIRMED, p, FIXED, null),
                new Cycle(20, 3, 10, 7, FIXED, FIXED, Channel.WEB, RegistrationStatus.CONFIRMED, p, FIXED, null),
                new Cycle(20, 3, 10, 42, FIXED, FIXED, Channel.WEB, RegistrationStatus.CONFIRMED, p, FIXED, FIXED),
                new Cycle(20, 3, 10, 42, FIXED, FIXED, Channel.WEB, RegistrationStatus.CONFIRMED, p, null, null),
                cycle(price("FIVE_HOURS", "38000", true, "USD"), Channel.WEB, RegistrationStatus.CONFIRMED));
        for (var value : invalid) {
            when(prices.cycle(20, 3)).thenReturn(Optional.of(value));
            assertThat(service.view(entry, 42, RU)).isEmpty();
        }
        verifyNoInteractions(payments, receipts);
    }

    private PlayerTelegramEventPayments service(PlayerTelegramEventPaymentProperties properties) {
        var recipient = new PlayerTelegramPaymentProperties(true, false, null, 1L, "fixture.alias", "000111", List.of(
                new PlayerTelegramPaymentProperties.Rate("THREE_HOURS", new BigDecimal("28500"), new BigDecimal("17"), true),
                new PlayerTelegramPaymentProperties.Rate("FIVE_HOURS", new BigDecimal("38000"), new BigDecimal("22.5"), true),
                new PlayerTelegramPaymentProperties.Rate("THREE_HOURS", new BigDecimal("30000"), new BigDecimal("18"), false),
                new PlayerTelegramPaymentProperties.Rate("FIVE_HOURS", new BigDecimal("40000"), new BigDecimal("24"), false)));
        var tariffs = new PlayerTelegramTariffs(prices, mock(PlayerTelegramTariffProperties.class), messages, mock(PlayerTelegramEarlyPriceProperties.class));
        return new PlayerTelegramEventPayments(properties, recipient, events, prices, payments, receipts,
                new PlayerTelegramPaymentInstructions(recipient, prices, payments, messages), tariffs, messages);
    }

    private Price price(String code, String amount, boolean early, String currency) {
        var total = new BigDecimal(amount);
        var standard = early ? new BigDecimal(code.equals("THREE_HOURS") ? "30000" : "40000") : total;
        return new Price(code, code.equals("THREE_HOURS") ? 180 : 300, standard, currency,
                new BigDecimal(early ? "5" : "0"), standard.subtract(total), total, 1, early,
                early ? FIXED.minusSeconds(60) : null);
    }

    private Cycle cycle(Price price, Channel channel, RegistrationStatus status) {
        return new Cycle(20, 3, 10, 42, FIXED, FIXED, channel, status, price,
                status == RegistrationStatus.CONFIRMED ? FIXED : null, null);
    }

    private Payments.Entry payment(PaymentStatus status, boolean active) {
        return new Payments.Entry(1L, 20L, 10L, "Fixture", "Fixture", null, active, null,
                Payments.Details.builder().amount(new BigDecimal("38000")).currency("ARS").status(status).build());
    }

    private ReceiptData.Receipt receipt(long registration, long version, long player, boolean current, ReceiptData.State state) {
        return new ReceiptData.Receipt(UUID.randomUUID(), registration, version, player, "Fixture", "Fixture",
                "application/pdf", state, OffsetDateTime.now(), null, null, null, current);
    }
}
