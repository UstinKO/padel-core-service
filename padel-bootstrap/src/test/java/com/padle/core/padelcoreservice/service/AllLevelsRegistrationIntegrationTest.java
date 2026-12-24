package com.padle.core.padelcoreservice.service;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.padelcoreservice.service.calendar.EventSchedule;
import com.padle.core.application.registration.CanchaBookingLifecycle;
import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Configuration;
import com.padle.core.application.registration.CanchaBookingPricing.Offer;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;
import com.padle.core.application.registration.CanchaBookingPricing.Tariff;
import com.padle.core.application.registration.CanchaBookingStore;
import com.padle.core.persistence.tournament.TournamentStorageMapper;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.Payment;
import com.padle.core.persistence.tournament.PaymentRepository;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.testtournament.ManualTournamentRegistration;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.padelcoreservice.dto.PartnerRegistrationDto;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.application.registration.PlayerLevelRequiredException;
import com.padle.core.application.registration.PairRegistrationException;
import com.padle.core.application.registration.TournamentRegistrationException;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import com.padle.core.application.identity.PlayerIdentity;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.application.registration.CanchaSiteBookings;
import tools.jackson.databind.json.JsonMapper;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "app.scheduling.enabled=false", "app.analytics.meta.enabled=false",
        "cancha.booking.web.enabled=true", "telegram.players.booking.tariffs.enabled=true",
        "telegram.players.booking.tariffs.pilot-enabled=false",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false",
        "spring.mail.username=test", "spring.mail.password=test",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test",
        "recaptcha.site-key=test", "recaptcha.secret-key=test"
})
@Transactional
@AutoConfigureMockMvc
class AllLevelsRegistrationIntegrationTest {
    private static final AtomicLong PHONES = new AtomicLong(1110000000L);
    @Autowired TournamentService individual;
    @Autowired DoubleTournamentRegistrationService doubles;
    @Autowired TournamentRepository events;
    @Autowired TournamentRegistrationRepository registrations;
    @Autowired PlayerRepository players;
    @Autowired ClubRepository clubs;
    @Autowired CanchaBookingStore bookingStore;
    @Autowired CanchaBookingLifecycle pricing;
    @Autowired CanchaSiteBookings siteBooking;
    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired PaymentRepository payments;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;
    @Autowired ManualTournamentRegistration manual;
    @MockitoBean EmailService email;
    @MockitoBean TournamentNotificationService notifications;

    static Stream<Arguments> combinations() {
        return Arrays.stream(TournamentType.values()).flatMap(type -> {
            var modalities = switch (type) {
                case KING_OF_COURT -> Stream.of(Modalidad.INDIVIDUAL);
                case AMERICANO_TEAMS -> Stream.of(Modalidad.DOBLES);
                case AMERICANO, CANCHA_ABIERTA, PADEL_CLINIC -> Stream.of(Modalidad.INDIVIDUAL, Modalidad.DOBLES);
            };
            return modalities.flatMap(modality -> Arrays.stream(GenderFormat.values())
                    .map(gender -> Arguments.of(type, gender, modality)));
        });
    }

    @ParameterizedTest
    @MethodSource("combinations")
    void allLevelsKeepsNormalCapacityAndAcceptsDistantLevels(TournamentType type, GenderFormat gender, Modalidad modality) {
        var event = event(type, gender, Nivel.TODOS);
        event.setModalidad(modality);
        events.saveAndFlush(event);
        var strong = player(Nivel.C3);
        var beginner = player(Nivel.D9);
        if (event.getModalidad() == Modalidad.DOBLES) {
            registerPair(event, strong, beginner);
            assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), beginner.getId()).orElseThrow().getStatus())
                    .isEqualTo(RegistrationStatus.CONFIRMED);
            var next = player(Nivel.C9);
            registerPair(event, next, player(Nivel.D6));
            assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), next.getId()).orElseThrow().getStatus())
                    .isEqualTo(RegistrationStatus.WAITLIST);
        } else {
            individual.registerPlayer(event.getId(), strong.getId());
            assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), strong.getId()).orElseThrow().getStatus())
                    .isEqualTo(RegistrationStatus.CONFIRMED);
            individual.registerPlayer(event.getId(), beginner.getId());
            assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), beginner.getId()).orElseThrow().getStatus())
                    .isEqualTo(RegistrationStatus.WAITLIST);
        }
        assertThat(events.findById(event.getId()).orElseThrow().getCategoriaNivel()).isEqualTo(Nivel.TODOS);
    }

    @Test
    void allLevelsRequiresTheMainAndExistingPartnerProfiles() {
        var event = event(TournamentType.AMERICANO_TEAMS, GenderFormat.FEMENINO, Nivel.TODOS);
        var missing = player(Nivel.SIN_ESPECIFICAR);
        var filled = player(Nivel.C3);
        assertThatThrownBy(() -> registerPair(event, missing, filled)).isInstanceOf(PlayerLevelRequiredException.class);
        assertThatThrownBy(() -> registerPair(event, filled, missing)).isInstanceOf(PairRegistrationException.class)
                .hasMessage("PARTNER_LEVEL_REQUIRED");
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), filled.getId())).isEmpty();
        var clinic = event(TournamentType.PADEL_CLINIC, GenderFormat.MIXTO, Nivel.TODOS);
        assertThatThrownBy(() -> individual.registerPlayer(clinic.getId(), missing.getId()))
                .isInstanceOf(PlayerLevelRequiredException.class);
    }

    @Test
    void specificAndMissingEventCategoriesDoNotBecomeAllLevels() {
        var player = player(Nivel.C3);
        var specific = event(TournamentType.KING_OF_COURT, GenderFormat.MASCULINO, Nivel.C9);
        assertThatThrownBy(() -> individual.registerPlayer(specific.getId(), player.getId()))
                .isInstanceOf(TournamentRegistrationException.class);
        assertThatThrownBy(() -> event(TournamentType.AMERICANO, GenderFormat.MIXTO, null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void personalPublicationDoesNotChangeWebsiteOrAnotherTelegramPlayer() {
        var event = cancha();
        var target = player(Nivel.C6);
        var other = player(Nivel.C6);
        pilotDraft(event, 1, "40000");
        bookingStore.publishPilot(event.getId(), 1, target.getId(), 1, Instant.now());
        assertThat(bookingStore.configuration(event.getId())).isEmpty();
        assertThat(bookingStore.configuration(event.getId(), target.getId(), Channel.WEB)).isEmpty();
        assertThat(bookingStore.configuration(event.getId(), other.getId(), Channel.TELEGRAM)).isEmpty();
        var selected = pricing.review(priceEvent(event), CanchaBookingPricing.FIVE_HOURS, Channel.TELEGRAM, target.getId());
        assertThatThrownBy(() -> individual.registerPlayerFromTelegramWithPrice(event.getId(), other.getId(), selected))
                .isInstanceOf(TournamentRegistrationException.class);
        assertThatThrownBy(() -> individual.registerPlayerWithPrice(event.getId(), target.getId(), selected))
                .isInstanceOf(TournamentRegistrationException.class);
        var web = individual.registerPlayer(event.getId(), target.getId());
        assertThat(bookingStore.cycle(web.getId(), web.getCancellationVersion()).orElseThrow().price().tariffCode())
                .isEqualTo(CanchaBookingPricing.STANDARD);
        individual.cancelRegistration(event.getId(), target.getId(), "fixture cancellation");
        var normal = individual.registerPlayerFromTelegram(event.getId(), other.getId());
        assertThat(bookingStore.cycle(normal.getId(), 0).orElseThrow().price().tariffCode())
                .isEqualTo(CanchaBookingPricing.STANDARD);
        var own = individual.registerPlayerFromTelegramWithPrice(event.getId(), target.getId(), selected);
        assertThat(bookingStore.cycle(own.getId(), own.getCancellationVersion()).orElseThrow().price().finalAmount())
                .isEqualByComparingTo("40000");
        assertThat(payments.findByRegistrationId(own.getId())).isEmpty();
    }

    @Test
    void newDraftDoesNotChangePersonalPublicationAndRepublishingChangesQuote() {
        var event = cancha();
        var target = player(Nivel.C6);
        pilotDraft(event, 1, "40000");
        bookingStore.publishPilot(event.getId(), 1, target.getId(), 1, Instant.now());
        bookingStore.publishPilot(event.getId(), 1, target.getId(), 1, Instant.now());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM cancha_booking_pilot_publications WHERE event_id=?",
                Long.class, event.getId())).isEqualTo(1);
        var selected = pricing.review(priceEvent(event), CanchaBookingPricing.FIVE_HOURS, Channel.TELEGRAM, target.getId());
        pilotDraft(event, 2, "45000");
        assertThat(pricing.prepare(priceEvent(event), selected, Channel.TELEGRAM, target.getId()).price().finalAmount())
                .isEqualByComparingTo("40000");
        bookingStore.publishPilot(event.getId(), 2, target.getId(), 1, Instant.now());
        assertThatThrownBy(() -> pricing.prepare(priceEvent(event), selected, Channel.TELEGRAM, target.getId()))
                .isInstanceOf(CanchaBookingPricing.Rejected.class);
        assertThat(bookingStore.configuration(event.getId(), target.getId(), Channel.TELEGRAM).orElseThrow().revision())
                .isEqualTo(2);
        assertThat(bookingStore.configuration(event.getId())).isEmpty();
        assertThatThrownBy(() -> bookingStore.publishPilot(event.getId(), 1, target.getId(), 1, Instant.now()))
                .isInstanceOf(InvalidDataAccessApiUsageException.class).hasRootCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void personalReserveUsesItsOwnPublishedPriceOnPromotion() {
        var event = cancha();
        event.setCupoMax(1);
        events.saveAndFlush(event);
        var main = player(Nivel.C6);
        var target = player(Nivel.C6);
        pilotDraft(event, 1, "40000");
        bookingStore.publishPilot(event.getId(), 1, target.getId(), 1, Instant.now());
        individual.registerPlayer(event.getId(), main.getId());
        var selected = pricing.review(priceEvent(event), CanchaBookingPricing.FIVE_HOURS, Channel.TELEGRAM, target.getId());
        var reserve = individual.registerPlayerFromTelegramWithPrice(event.getId(), target.getId(), selected);
        assertThat(bookingStore.cycle(reserve.getId(), 0).orElseThrow().fixedAt()).isNull();
        pilotDraft(event, 2, "45000");
        bookingStore.publishPilot(event.getId(), 2, target.getId(), 1, Instant.now());
        individual.cancelRegistration(event.getId(), main.getId(), "fixture cancellation");
        var promoted = bookingStore.cycle(reserve.getId(), 0).orElseThrow();
        assertThat(promoted.status()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(promoted.price().finalAmount()).isEqualByComparingTo("45000");
        assertThat(promoted.fixedAt()).isNotNull();
        assertThat(payments.findByRegistrationId(reserve.getId())).isEmpty();
    }

    private void pilotDraft(Tournament event, long revision, String fiveAmount) {
        var tariffs = List.of(new Tariff(CanchaBookingPricing.THREE_HOURS, 180, new BigDecimal("30000"), "ARS", true),
                new Tariff(CanchaBookingPricing.FIVE_HOURS, 300, new BigDecimal(fiveAmount), "ARS", true));
        bookingStore.saveDraft(event.getId(), revision - 1, new Configuration(revision, tariffs, Offer.disabled()), 1, Instant.now());
    }

    private CanchaBookingLifecycle.Event priceEvent(Tournament event) {
        return new CanchaBookingLifecycle.Event(event.getId(), EventSchedule.start(event.getFechaInicio(),
                event.getHoraInicio(), event.getTimeZone()).toInstant(), event.getPrecio(), event.getMoneda(), 300);
    }

    @Test
    void canchaFixedPricesAreIndependentFromPaymentAndLaterSettings() {
        var event = cancha();
        configure(event, true, null);
        var first = player(Nivel.C6);
        var quote = quote(event, CanchaBookingPricing.THREE_HOURS, Channel.TELEGRAM);
        var saved = individual.registerPlayerFromTelegramWithPrice(event.getId(), first.getId(), quote);
        var cycle = bookingStore.cycle(saved.getId(), 0).orElseThrow();
        assertThat(cycle.price().finalAmount()).isEqualByComparingTo("27000");
        assertThat(cycle.fixedAt()).isNotNull();
        assertThat(cycle.channel()).isEqualTo(Channel.TELEGRAM);
        var row = registrations.findById(saved.getId()).orElseThrow();
        assertThat(row.getAttended()).isFalse();
        assertThat(row.getParticipationConfirmed()).isFalse();
        assertThat(row.getPayments()).isEmpty();
        configure(event, false, null);
        event.setFechaInicio(event.getFechaInicio().plusDays(1));
        events.saveAndFlush(event);
        assertThat(bookingStore.cycle(saved.getId(), 0).orElseThrow().price()).isEqualTo(cycle.price());
        assertThat(bookingStore.history(event.getId())).extracting(CanchaBookingStore.Entry::action)
                .containsExactly(CanchaBookingPricing.Action.REGISTERED, CanchaBookingPricing.Action.PRICE_FIXED);
    }

    @Test
    void canchaWebsiteCannotReuseTelegramDiscountAndMissingSelectionDoesNotRegister() {
        var event = cancha();
        configure(event, true, null);
        var player = player(Nivel.C6);
        var telegram = quote(event, CanchaBookingPricing.FIVE_HOURS, Channel.TELEGRAM);
        assertThat(telegram.price().finalAmount()).isEqualByComparingTo("36000");
        assertThatThrownBy(() -> individual.registerPlayerWithPrice(event.getId(), player.getId(), telegram))
                .isInstanceOf(TournamentRegistrationException.class);
        assertThatThrownBy(() -> individual.registerPlayer(event.getId(), player.getId()))
                .isInstanceOf(TournamentRegistrationException.class);
        assertThat(bookingStore.cycles(event.getId())).isEmpty();
        var website = quote(event, CanchaBookingPricing.FIVE_HOURS, Channel.WEB);
        assertThat(website.price().finalAmount()).isEqualByComparingTo("40000");
    }

    @Test
    void canchaReserveFixesCurrentPriceOnPromotionWithoutChangingQueueOrOldCycle() {
        var event = cancha();
        configure(event, true, null);
        var first = player(Nivel.C6);
        var second = player(Nivel.C6);
        var main = individual.registerPlayerFromTelegramWithPrice(event.getId(), first.getId(),
                quote(event, CanchaBookingPricing.THREE_HOURS, Channel.TELEGRAM));
        var reserve = individual.registerPlayerFromTelegramWithPrice(event.getId(), second.getId(),
                quote(event, CanchaBookingPricing.FIVE_HOURS, Channel.TELEGRAM));
        var waiting = bookingStore.cycle(reserve.getId(), 0).orElseThrow();
        assertThat(waiting.status()).isEqualTo(RegistrationStatus.WAITLIST);
        assertThat(waiting.price().finalAmount()).isEqualByComparingTo("36000");
        assertThat(waiting.fixedAt()).isNull();
        configure(event, true, Instant.now().minusSeconds(1));
        individual.cancelRegistration(event.getId(), first.getId(), "QA cancellation");
        var promoted = bookingStore.cycle(reserve.getId(), 0).orElseThrow();
        assertThat(promoted.status()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(promoted.price().finalAmount()).isEqualByComparingTo("40000");
        assertThat(promoted.price().earlyBooking()).isFalse();
        assertThat(promoted.fixedAt()).isNotNull();
        assertThat(bookingStore.cycle(main.getId(), 0).orElseThrow().price().finalAmount()).isEqualByComparingTo("27000");
        assertThat(bookingStore.history(event.getId()).stream().filter(entry -> entry.registrationId() == reserve.getId()))
                .extracting(CanchaBookingStore.Entry::action).containsExactly(CanchaBookingPricing.Action.REGISTERED,
                        CanchaBookingPricing.Action.PRICE_FIXED, CanchaBookingPricing.Action.PROMOTED);
    }

    @Test
    void canchaReactivationKeepsPastPriceCancellationAndPaymentInAnotherCycle() {
        var event = cancha();
        configure(event, true, null);
        var player = player(Nivel.C6);
        var first = individual.registerPlayerFromTelegramWithPrice(event.getId(), player.getId(),
                quote(event, CanchaBookingPricing.THREE_HOURS, Channel.TELEGRAM));
        var paid = payments.saveAndFlush(Payment.builder().registration(registrations.findById(first.getId()).orElseThrow())
                .amount(new BigDecimal("27000")).currency("ARS").status(PaymentStatus.PAID).build());
        individual.cancelRegistration(event.getId(), player.getId(), "QA cancellation");
        configure(event, true, Instant.now().minusSeconds(1));
        var next = individual.registerPlayerFromTelegramWithPrice(event.getId(), player.getId(),
                quote(event, CanchaBookingPricing.FIVE_HOURS, Channel.TELEGRAM));
        assertThat(next.getId()).isEqualTo(first.getId());
        assertThat(bookingStore.cycle(first.getId(), 0).orElseThrow().cancelledAt()).isNotNull();
        assertThat(bookingStore.cycle(first.getId(), 0).orElseThrow().price().finalAmount()).isEqualByComparingTo("27000");
        assertThat(bookingStore.cycle(first.getId(), 1).orElseThrow().price().finalAmount()).isEqualByComparingTo("40000");
        assertThat(bookingStore.history(event.getId()).stream().filter(entry -> entry.action() == CanchaBookingPricing.Action.CANCELLED))
                .singleElement().satisfies(entry -> assertThat(entry.cancellationEventId()).isNotNull());
        assertThat(payments.findById(paid.getId()).orElseThrow().getAmount()).isEqualByComparingTo("27000");
        assertThat(payments.findById(paid.getId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.PAID);
    }

    @Test
    void canchaChangedTariffRevisionOrEventRequiresNewPriceReview() {
        var event = cancha();
        configure(event, true, null);
        var player = player(Nivel.C6);
        var original = quote(event, CanchaBookingPricing.THREE_HOURS, Channel.TELEGRAM);
        var previous = bookingStore.configuration(event.getId()).orElseThrow();
        var tariffs = List.of(new Tariff(CanchaBookingPricing.THREE_HOURS, 180, new BigDecimal("32000"), "ARS", true),
                CanchaBookingPricing.standardTariffs().get(1));
        bookingStore.configure(event.getId(), previous.revision(), new Configuration(previous.revision() + 1, tariffs, previous.offer()),
                1, Instant.now());
        assertThatThrownBy(() -> individual.registerPlayerFromTelegramWithPrice(event.getId(), player.getId(), original))
                .isInstanceOf(TournamentRegistrationException.class);
        assertThat(bookingStore.cycles(event.getId())).isEmpty();
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId())).isEmpty();
        assertThat(quote(event, CanchaBookingPricing.THREE_HOURS, Channel.TELEGRAM).price().finalAmount())
                .isEqualByComparingTo("28800");
    }

    @Test
    void canchaDefaultTariffsDoNotEnableEarlyBookingAndLegacyPriceRemainsAvailable() {
        var event = cancha();
        var player = player(Nivel.C6);
        var registered = individual.registerPlayer(event.getId(), player.getId());
        var price = bookingStore.cycle(registered.getId(), 0).orElseThrow().price();
        assertThat(price.tariffCode()).isEqualTo(CanchaBookingPricing.STANDARD);
        assertThat(price.finalAmount()).isEqualByComparingTo("30000");
        assertThat(price.earlyBooking()).isFalse();
        assertThat(bookingStore.configuration(event.getId())).isEmpty();
        var other = cancha();
        bookingStore.configure(other.getId(), 0, new Configuration(1, CanchaBookingPricing.standardTariffs(), Offer.disabled()), 1, Instant.now());
        assertThat(quote(other, CanchaBookingPricing.FIVE_HOURS, Channel.TELEGRAM).price().finalAmount())
                .isEqualByComparingTo("40000");
        assertThat(bookingStore.configuration(other.getId()).orElseThrow().offer().enabled()).isFalse();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void canchaRegistrationPriceAndHistoryRollBackTogether() {
        var id = new AtomicLong();
        var tx = new TransactionTemplate(transactionManager);
        assertThatThrownBy(() -> tx.execute(status -> {
            var event = cancha();
            id.set(event.getId());
            configure(event, true, null);
            var player = player(Nivel.C6);
            var registered = individual.registerPlayerFromTelegramWithPrice(event.getId(), player.getId(),
                    quote(event, CanchaBookingPricing.THREE_HOURS, Channel.TELEGRAM));
            assertThat(bookingStore.cycle(registered.getId(), 0)).isPresent();
            throw new IllegalStateException("Rollback registration and price");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(events.findById(id.get())).isEmpty();
        assertThat(bookingStore.cycles(id.get())).isEmpty();
        assertThat(bookingStore.history(id.get())).isEmpty();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void canchaConcurrentLastPlaceKeepsOneMainAndOneReserveWithTheirPrices() throws Exception {
        var tx = new TransactionTemplate(transactionManager);
        var fixture = tx.execute(status -> {
            var event = cancha();
            configure(event, true, null);
            return new CanchaRace(event, player(Nivel.C6).getId(), player(Nivel.C6).getId(),
                    quote(event, CanchaBookingPricing.THREE_HOURS, Channel.TELEGRAM),
                    quote(event, CanchaBookingPricing.FIVE_HOURS, Channel.TELEGRAM));
        });
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            var first = pool.submit(() -> { start.await(); return individual.registerPlayerFromTelegramWithPrice(
                    fixture.event().getId(), fixture.first(), fixture.three()); });
            var second = pool.submit(() -> { start.await(); return individual.registerPlayerFromTelegramWithPrice(
                    fixture.event().getId(), fixture.second(), fixture.five()); });
            start.countDown();
            assertThat(List.of(first.get(30, TimeUnit.SECONDS).getStatus(), second.get(30, TimeUnit.SECONDS).getStatus()))
                    .containsExactlyInAnyOrder(RegistrationStatus.CONFIRMED, RegistrationStatus.WAITLIST);
            var cycles = bookingStore.cycles(fixture.event().getId());
            assertThat(cycles).hasSize(2);
            assertThat(cycles.stream().filter(row -> row.fixedAt() != null)).hasSize(1);
            assertThat(cycles).extracting(row -> row.price().finalAmount().intValueExact()).containsExactlyInAnyOrder(27000, 36000);
        } finally {
            pool.shutdownNow();
            tx.executeWithoutResult(status -> cleanCanchaRace(fixture));
        }
    }

    private void cleanCanchaRace(CanchaRace fixture) {
        long eventId = fixture.event().getId();
        jdbc.update("DELETE FROM cancha_booking_history WHERE registration_id IN (SELECT registration_id FROM cancha_booking_cycles WHERE event_id=?)", eventId);
        jdbc.update("DELETE FROM cancha_booking_cycles WHERE event_id=?", eventId);
        jdbc.update("DELETE FROM cancha_booking_tariffs WHERE event_id=?", eventId);
        jdbc.update("DELETE FROM cancha_booking_configurations WHERE event_id=?", eventId);
        jdbc.update("DELETE FROM admin_registration_requests_db WHERE tournament_id=?", eventId);
        jdbc.update("DELETE FROM marketing_events_db WHERE tournament_id=?", eventId);
        jdbc.update("DELETE FROM marketing_registrations_db WHERE registration_id IN (SELECT id FROM tournament_registrations_db WHERE tournament_id=?)", eventId);
        jdbc.update("DELETE FROM tournament_registrations_db WHERE tournament_id=?", eventId);
        jdbc.update("DELETE FROM tournaments_db WHERE id=?", eventId);
        jdbc.update("DELETE FROM player_padel_db WHERE id IN (?,?)", fixture.first(), fixture.second());
        jdbc.update("DELETE FROM club_db WHERE id=?", fixture.event().getClubId());
    }

    private record CanchaRace(Tournament event, long first, long second, Quote three, Quote five) { }

    @Test
    void canchaPriceReviewCannotBeTransferredToAnotherEvent() {
        var first = cancha();
        var second = cancha();
        configure(first, true, null);
        configure(second, true, null);
        var player = player(Nivel.C6);
        var reviewed = quote(first, CanchaBookingPricing.THREE_HOURS, Channel.TELEGRAM);
        assertThatThrownBy(() -> individual.registerPlayerFromTelegramWithPrice(second.getId(), player.getId(), reviewed))
                .isInstanceOf(TournamentRegistrationException.class);
        assertThat(bookingStore.cycles(second.getId())).isEmpty();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void canchaManualRegistrationAndItsRepeatKeepOneStandardPriceCycle() {
        var tx = new TransactionTemplate(transactionManager);
        var fixture = tx.execute(status -> new CanchaRace(cancha(), player(Nivel.C6).getId(), player(Nivel.C6).getId(), null, null));
        try {
            var request = List.of(ManualTournamentRegistration.Player.existing(fixture.first()));
            assertThat(manual.register(fixture.event().getId(), request, null, () -> "unused"))
                    .isInstanceOf(ManualTournamentRegistration.Registered.class);
            assertThat(manual.register(fixture.event().getId(), request, null, () -> "unused"))
                    .isInstanceOf(ManualTournamentRegistration.Registered.class);
            assertThat(bookingStore.cycles(fixture.event().getId())).singleElement().satisfies(cycle -> {
                assertThat(cycle.channel()).isEqualTo(Channel.ORGANIZER);
                assertThat(cycle.price().tariffCode()).isEqualTo(CanchaBookingPricing.STANDARD);
                assertThat(cycle.price().finalAmount()).isEqualByComparingTo("30000");
                assertThat(cycle.price().earlyBooking()).isFalse();
                assertThat(cycle.fixedAt()).isNotNull();
            });
            assertThat(bookingStore.history(fixture.event().getId())).hasSize(2);
            tx.executeWithoutResult(status -> individual.cancelRegistration(fixture.event().getId(), fixture.first(), "QA cancellation"));
            assertThat(manual.register(fixture.event().getId(), request, null, () -> "unused"))
                    .isInstanceOf(ManualTournamentRegistration.Registered.class);
            assertThat(bookingStore.cycles(fixture.event().getId())).hasSize(2);
            assertThat(bookingStore.history(fixture.event().getId())).hasSize(5);
        } finally {
            tx.executeWithoutResult(status -> cleanCanchaRace(fixture));
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void canchaManualFailureAfterSavingPriceRollsBackRegistrationAndHistory() {
        var tx = new TransactionTemplate(transactionManager);
        var fixture = tx.execute(status -> new CanchaRace(cancha(), player(Nivel.C6).getId(), player(Nivel.C6).getId(), null, null));
        String constraint = "qa_booking_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("ALTER TABLE admin_registration_requests_db ADD CONSTRAINT " + constraint
                + " CHECK (tournament_id <> " + fixture.event().getId() + ") NOT VALID");
        try {
            var result = manual.register(fixture.event().getId(), List.of(ManualTournamentRegistration.Player.existing(fixture.first())),
                    UUID.randomUUID(), () -> "unused");
            assertThat(result).isInstanceOf(ManualTournamentRegistration.Failed.class);
            assertThat(registrations.findByTournamentIdAndPlayerId(fixture.event().getId(), fixture.first())).isEmpty();
            assertThat(bookingStore.cycles(fixture.event().getId())).isEmpty();
            assertThat(bookingStore.history(fixture.event().getId())).isEmpty();
        } finally {
            jdbc.execute("ALTER TABLE admin_registration_requests_db DROP CONSTRAINT " + constraint);
            tx.executeWithoutResult(status -> cleanCanchaRace(fixture));
        }
    }

    @Test
    void siteTariffsExposeOnlyPublishedPricesAndOwnCurrentCycle() throws Exception {
        var event = cancha();
        var target = player(Nivel.C6);
        var other = player(Nivel.C6);
        pilotDraft(event, 1, "40000");
        mvc.perform(get(siteUrl(event))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.configured").value(false)).andExpect(jsonPath("$.tariffs.length()").value(0L));
        bookingStore.configure(event.getId(), 1, new Configuration(2, CanchaBookingPricing.standardTariffs(), Offer.disabled()), 1, Instant.now());
        mvc.perform(get(siteUrl(event))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.tariffs.length()").value(2L))
                .andExpect(jsonPath("$.registrationPrices.length()").value(0L));
        var reviewed = siteBooking.review(event.getId(), target.getId(), CanchaBookingPricing.FIVE_HOURS);
        assertThat(reviewed.price().finalAmount()).isEqualByComparingTo("40000");
        assertThat(reviewed.price().earlyBooking()).isFalse();
        var confirmed = siteBooking.confirm(event.getId(), target.getId(), reviewed.token());
        assertThat(confirmed.registrationPrice().preliminary()).isFalse();
        assertThat(payments.findByRegistrationId(confirmed.registrationPrice().registrationId())).isEmpty();
        mvc.perform(get(siteUrl(event))).andExpect(status().isOk()).andExpect(jsonPath("$.registrationPrices.length()").value(0L));
        mvc.perform(get(siteUrl(event)).with(user(principal(other)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationPrices.length()").value(0L));
        mvc.perform(get(siteUrl(event)).with(user(principal(target)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationPrices[0].price.finalAmount").value(40000));
        mvc.perform(get("/players/booking-prices").param("playerId", other.getId().toString()).with(user(principal(target))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1L))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].price.tariffCode").value("FIVE_HOURS"));
        String organizerUrl = "/api/admin/tournaments/" + event.getId() + "/booking-prices";
        var administrator = Owner.builder().id(1L).email("admin@example.test").role(OwnerRole.SUPER_ADMIN).build();
        var outsider = Owner.builder().id(-1L).email("outsider@example.test").role(OwnerRole.ORGANIZER).build();
        mvc.perform(get(organizerUrl).accept("application/json").with(user(principal(target))))
                .andExpect(status().isForbidden());
        mvc.perform(get(organizerUrl).accept("application/json").with(user(outsider)))
                .andExpect(status().isForbidden());
        mvc.perform(get(organizerUrl).accept("application/json").with(user(administrator)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].registrationId").value(confirmed.registrationPrice().registrationId()))
                .andExpect(jsonPath("$[0].price.tariffCode").value("FIVE_HOURS"));
    }

    @Test
    void siteReviewAndConfirmRequireCsrfAndTrustedPlayer() throws Exception {
        var event = cancha();
        configure(event, false, null);
        var target = player(Nivel.C6);
        var other = player(Nivel.C6);
        String reviewUrl = "/players/tournaments/" + event.getId() + "/booking-review";
        mvc.perform(post(reviewUrl).accept("application/json").with(user(principal(target))).contentType("application/json")
                        .content("{\"tariffCode\":\"THREE_HOURS\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(reviewUrl).accept("application/json").with(user(principal(target))).with(csrf()).contentType("application/json")
                        .content("{\"tariffCode\":\"STANDARD\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("CANCHA_BOOKING_INVALID"));
        var response = mvc.perform(post(reviewUrl).accept("application/json").with(user(principal(target))).with(csrf()).contentType("application/json")
                        .content("{\"tariffCode\":\"THREE_HOURS\",\"amount\":1,\"channel\":\"TELEGRAM\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.price.finalAmount").value(30000))
                .andReturn().getResponse().getContentAsString();
        var token = json.readTree(response).get("token").asText();
        String confirmUrl = "/players/tournaments/" + event.getId() + "/booking-confirm";
        mvc.perform(post(confirmUrl).accept("application/json").with(user(principal(other))).with(csrf()).contentType("application/json")
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("CANCHA_BOOKING_CHANGED"));
        mvc.perform(post(confirmUrl).accept("application/json").with(user(principal(target))).with(csrf()).contentType("application/json")
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.registrationPrice.price.finalAmount").value(30000));
        mvc.perform(post(confirmUrl).accept("application/json").with(user(principal(target))).with(csrf()).contentType("application/json")
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isConflict());
        assertThat(bookingStore.cycles(event.getId())).singleElement().satisfies(cycle -> {
            assertThat(cycle.channel()).isEqualTo(Channel.WEB);
            assertThat(cycle.price().earlyBooking()).isFalse();
        });
    }

    @Test
    void siteOldReviewCannotRegisterAfterCancellationOrIntoAnotherEvent() {
        var event = cancha();
        var another = cancha();
        configure(event, false, null);
        configure(another, false, null);
        var target = player(Nivel.C6);
        var reviewed = siteBooking.review(event.getId(), target.getId(), CanchaBookingPricing.THREE_HOURS);
        assertThatThrownBy(() -> siteBooking.confirm(another.getId(), target.getId(), reviewed.token()))
                .isInstanceOfSatisfying(CanchaSiteBookings.Rejected.class,
                        error -> assertThat(error.problem()).isEqualTo(CanchaSiteBookings.Problem.CHANGED));
        var first = siteBooking.confirm(event.getId(), target.getId(), reviewed.token());
        individual.cancelRegistration(event.getId(), target.getId(), "QA cancellation");
        assertThat(siteBooking.ownPrices(target.getId())).isEmpty();
        assertThatThrownBy(() -> siteBooking.confirm(event.getId(), target.getId(), reviewed.token()))
                .isInstanceOfSatisfying(CanchaSiteBookings.Rejected.class,
                        error -> assertThat(error.problem()).isEqualTo(CanchaSiteBookings.Problem.CHANGED));
        event.setCupoMax(1);
        events.saveAndFlush(event);
        registrations.saveAndFlush(TournamentRegistration.builder().tournament(event).player(player(Nivel.C6))
                .status(RegistrationStatus.WAITLIST).waitlistPosition(1).isActive(true).build());
        var next = siteBooking.review(event.getId(), target.getId(), CanchaBookingPricing.FIVE_HOURS);
        assertThat(next.status()).isEqualTo(RegistrationStatus.CONFIRMED);
        var second = siteBooking.confirm(event.getId(), target.getId(), next.token());
        assertThat(second.status()).isEqualTo(next.status());
        assertThat(second.registrationPrice().registrationId()).isEqualTo(first.registrationPrice().registrationId());
        assertThat(second.registrationPrice().version()).isGreaterThan(first.registrationPrice().version());
        assertThat(bookingStore.cycles(event.getId())).hasSize(2);
        assertThat(siteBooking.ownPrices(target.getId())).singleElement()
                .satisfies(price -> assertThat(price.price().finalAmount()).isEqualByComparingTo("40000"));
    }

    @Test
    void siteReserveKeepsPreliminaryPriceAndFixesItOnPromotion() {
        var event = cancha();
        configure(event, false, null);
        var main = player(Nivel.C6);
        var waiting = player(Nivel.C6);
        var first = siteBooking.review(event.getId(), main.getId(), CanchaBookingPricing.THREE_HOURS);
        siteBooking.confirm(event.getId(), main.getId(), first.token());
        var review = siteBooking.review(event.getId(), waiting.getId(), CanchaBookingPricing.FIVE_HOURS);
        assertThat(review.status()).isEqualTo(RegistrationStatus.WAITLIST);
        var reserve = siteBooking.confirm(event.getId(), waiting.getId(), review.token());
        assertThat(reserve.registrationPrice().preliminary()).isTrue();
        individual.cancelRegistration(event.getId(), main.getId(), "QA cancellation");
        assertThat(siteBooking.ownPrices(waiting.getId())).singleElement().satisfies(price -> {
            assertThat(price.preliminary()).isFalse();
            assertThat(price.price().finalAmount()).isEqualByComparingTo("40000");
        });
    }

    @Test
    void siteChangedPriceCapacityOrScheduleRequiresNewReview() {
        var event = cancha();
        configure(event, false, null);
        var target = player(Nivel.C6);
        var oldPrice = siteBooking.review(event.getId(), target.getId(), CanchaBookingPricing.THREE_HOURS);
        configure(event, false, null);
        assertThatThrownBy(() -> siteBooking.confirm(event.getId(), target.getId(), oldPrice.token()))
                .isInstanceOf(TournamentRegistrationException.class);
        var oldCapacity = siteBooking.review(event.getId(), target.getId(), CanchaBookingPricing.THREE_HOURS);
        var other = player(Nivel.C6);
        var otherQuote = quote(event, CanchaBookingPricing.FIVE_HOURS, Channel.WEB);
        individual.registerPlayerWithPrice(event.getId(), other.getId(), otherQuote);
        assertThatThrownBy(() -> siteBooking.confirm(event.getId(), target.getId(), oldCapacity.token()))
                .isInstanceOfSatisfying(CanchaSiteBookings.Rejected.class,
                        error -> assertThat(error.problem()).isEqualTo(CanchaSiteBookings.Problem.CHANGED));
        var oldSchedule = siteBooking.review(event.getId(), target.getId(), CanchaBookingPricing.THREE_HOURS);
        event.setHoraInicio(LocalTime.of(15, 0)); events.saveAndFlush(event);
        assertThatThrownBy(() -> siteBooking.confirm(event.getId(), target.getId(), oldSchedule.token()))
                .isInstanceOfSatisfying(CanchaSiteBookings.Rejected.class,
                        error -> assertThat(error.problem()).isEqualTo(CanchaSiteBookings.Problem.CHANGED));
        assertThat(bookingStore.cycles(event.getId())).hasSize(1);
    }

    @Test
    void generalPublicationReplacesOlderPersonalPilotForBothChannels() {
        var event = cancha();
        var target = player(Nivel.C6);
        pilotDraft(event, 1, "40000");
        bookingStore.publishPilot(event.getId(), 1, target.getId(), 1, Instant.now());
        var old = pricing.review(priceEvent(event), CanchaBookingPricing.FIVE_HOURS, Channel.TELEGRAM, target.getId());
        bookingStore.configure(event.getId(), 1, new Configuration(2, CanchaBookingPricing.standardTariffs(), Offer.disabled()), 1, Instant.now());
        assertThat(bookingStore.configuration(event.getId(), target.getId(), Channel.TELEGRAM).orElseThrow().revision()).isEqualTo(2);
        assertThat(bookingStore.configuration(event.getId(), target.getId(), Channel.WEB).orElseThrow().revision()).isEqualTo(2);
        assertThatThrownBy(() -> pricing.prepare(priceEvent(event), old, Channel.TELEGRAM, target.getId()))
                .isInstanceOf(CanchaBookingPricing.Rejected.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void siteRegistrationAndPriceRollBackTogetherAndCanBeRetried() {
        var tx = new TransactionTemplate(transactionManager);
        var fixture = tx.execute(status -> {
            var event = cancha();
            configure(event, false, null);
            return new CanchaRace(event, player(Nivel.C6).getId(), player(Nivel.C6).getId(), null, null);
        });
        try {
            var reviewed = siteBooking.review(fixture.event().getId(), fixture.first(), CanchaBookingPricing.THREE_HOURS);
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                siteBooking.confirm(fixture.event().getId(), fixture.first(), reviewed.token());
                throw new IllegalStateException("QA rollback");
            })).isInstanceOf(IllegalStateException.class);
            assertThat(bookingStore.cycles(fixture.event().getId())).isEmpty();
            assertThat(siteBooking.ownPrices(fixture.first())).isEmpty();
            var saved = siteBooking.confirm(fixture.event().getId(), fixture.first(), reviewed.token());
            assertThat(saved.registrationPrice().price().finalAmount()).isEqualByComparingTo("30000");
        } finally {
            tx.executeWithoutResult(status -> cleanCanchaRace(fixture));
        }
    }

    private String siteUrl(Tournament event) { return "/api/tournaments/" + event.getId() + "/booking-prices"; }

    private PlayerPrincipal principal(PlayerPadel player) {
        return new PlayerPrincipal(new PlayerIdentity(player.getId(), player.getEmail()), player.getNombre(), player.getApellido(),
                player.getPasswordHash(), true, true, true, "ru");
    }

    private Tournament cancha() {
        var event = event(TournamentType.CANCHA_ABIERTA, GenderFormat.MIXTO, Nivel.TODOS);
        event.setPrecio(new BigDecimal("30000"));
        event.setDurationMinutes(300);
        return events.saveAndFlush(event);
    }

    private void configure(Tournament event, boolean enabled, Instant deadline) {
        long revision = bookingStore.configuration(event.getId()).map(Configuration::revision).orElse(0L);
        var offer = new Offer(enabled, BigDecimal.TEN, deadline == null ? 48 : null, deadline,
                Set.of(Channel.TELEGRAM), Set.of(CanchaBookingPricing.THREE_HOURS, CanchaBookingPricing.FIVE_HOURS));
        bookingStore.configure(event.getId(), revision, new Configuration(revision + 1, CanchaBookingPricing.standardTariffs(), offer),
                1, Instant.now());
    }

    private Quote quote(Tournament event, String tariff, Channel channel) {
        return pricing.review(CanchaRegistrationPrices.event(TournamentStorageMapper.INSTANCE.snapshot(event)), tariff, channel);
    }

    @Test
    void canchaLegacyReserveDoesNotInventChannelOrRegistrationInstant() {
        var event = cancha();
        var main = player(Nivel.C6);
        individual.registerPlayer(event.getId(), main.getId());
        var reservePlayer = player(Nivel.C6);
        var reserve = registrations.saveAndFlush(TournamentRegistration.builder().tournament(event).player(reservePlayer)
                .status(RegistrationStatus.WAITLIST).waitlistPosition(1).isActive(true).build());
        configure(event, true, null);
        individual.cancelRegistration(event.getId(), main.getId(), "QA cancellation");
        var cycle = bookingStore.cycle(reserve.getId(), 0).orElseThrow();
        assertThat(cycle.registeredAt()).isNull();
        assertThat(cycle.channel()).isEqualTo(Channel.UNKNOWN);
        assertThat(cycle.fixedAt()).isNotNull();
        assertThat(cycle.price().earlyBooking()).isFalse();
        assertThat(cycle.price().finalAmount()).isEqualByComparingTo("30000");
        assertThat(bookingStore.history(event.getId()).stream().filter(entry -> entry.registrationId() == reserve.getId()))
                .extracting(CanchaBookingStore.Entry::action).containsExactly(CanchaBookingPricing.Action.OBSERVED,
                        CanchaBookingPricing.Action.PRICE_FIXED, CanchaBookingPricing.Action.PROMOTED);
    }

    private void registerPair(Tournament event, PlayerPadel first, PlayerPadel second) {
        var dto = individual.getTournamentDtoById(event.getId()).orElseThrow();
        doubles.registerForDoubleTournament(dto, first.getId(), PartnerRegistrationDto.builder()
                .existingUserId(second.getId()).build());
    }

    private Tournament event(TournamentType type, GenderFormat gender, Nivel level) {
        var club = clubs.saveAndFlush(Club.builder().nombre("All levels QA " + UUID.randomUUID()).isActive(true).build());
        return events.saveAndFlush(Tournament.builder().nombre("All levels QA").clubId(club.getId())
                .fechaInicio(LocalDate.now().plusDays(10)).horaInicio(LocalTime.NOON).generoFormato(gender)
                .categoriaNivel(level).tipo(type).modalidad(type == TournamentType.AMERICANO_TEAMS ? Modalidad.DOBLES : Modalidad.INDIVIDUAL)
                .contactoOrganizador("+5491123456789").cupoMax(1).precio(BigDecimal.ZERO).estado(TournamentStatus.REGISTRO_ABIERTO).isActive(true).build());
    }

    private PlayerPadel player(Nivel level) {
        String suffix = UUID.randomUUID().toString();
        return players.saveAndFlush(PlayerPadel.builder().nombre("All levels QA").apellido(suffix)
                .email(suffix + "@example.test").passwordHash("unused").activo(true).emailConfirmado(true)
                .preferredLocale("es").nivelJugador(level).telefono("+549" + PHONES.getAndIncrement()).build());
    }
}
