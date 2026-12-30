package com.padle.core.padelcoreservice.telegram;

import com.padle.core.padelcoreservice.config.LeagueTelegramProperties;
import com.padle.core.padelcoreservice.league.LeagueTelegramEntry;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.receipts.ReceiptRegistrations;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.PlayerEventOverview;
import com.padle.core.application.registration.PlayerEventOverview.*;
import com.padle.core.application.registration.PlayerParticipation;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramApi.Chat;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import com.padle.core.application.telegram.PlayerTelegramApi.User;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Reason;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Step;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramConnections.Connection;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramEventPayments;
import com.padle.core.application.telegram.PlayerTelegramOrganizerContact;
import com.padle.core.application.telegram.PlayerTelegramPaymentInstructions;
import com.padle.core.application.telegram.PlayerTelegramTariffs;
import com.padle.core.application.telegram.TelegramMenuSession;
import com.padle.core.application.tournament.*;
import com.padle.core.integrations.telegram.PlayerTelegramBookingTracking;
import com.padle.core.integrations.telegram.PlayerTelegramBookings;
import com.padle.core.integrations.telegram.PlayerTelegramMenu;
import com.padle.core.integrations.telegram.PlayerTelegramReceipts;
import com.padle.core.padelcoreservice.config.PlayerTelegramBookingProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramMenuProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramTariffProperties;
import com.padle.core.padelcoreservice.service.DoubleTournamentRegistrationService;
import com.padle.core.padelcoreservice.service.PairTermsService;
import com.padle.core.padelcoreservice.service.PlayerEventsService;
import com.padle.core.padelcoreservice.service.TournamentParticipationService;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerTelegramMenuTest {
    private static final PlayerTelegramConnections.Generation GENERATION =
            new PlayerTelegramConnections.Generation(42, 123, OffsetDateTime.parse("2026-01-01T10:00:00Z"));
    private final PlayerTelegramConnections store = mock(PlayerTelegramConnections.class);
    private final PlayerProfiles players = mock(PlayerProfiles.class);
    private final PlayerEventsService events = mock(PlayerEventsService.class);
    private final TournamentParticipationService participation = mock(TournamentParticipationService.class);
    private final ReceiptRegistrations receiptScope = mock(ReceiptRegistrations.class);
    private final PlayerTelegramDelivery delivery = mock(PlayerTelegramDelivery.class);
    private final PlayerTelegramApi api = mock(PlayerTelegramApi.class);
    private final PlayerTelegramOrganizerContact contact = mock(PlayerTelegramOrganizerContact.class);
    private static final long PLAYER_ID = 42L;
    private final UUID requestId = UUID.randomUUID();
    private final OffsetDateTime start = OffsetDateTime.parse("2030-12-01T12:00:00-03:00");
    private PlayerTelegramMenu menu;
    private PlayerTelegramMessages messages;

    @BeforeEach void setup() {
        var source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        messages = new PlayerTelegramMessages(source);
        menu = TelegramDialogConfiguration.playerTelegramMenu(store, players,
                new PlayerTelegramAccess(new PlayerTelegramProperties(true, "OnePadelFixtureBot", false, 24, 3,
                        null, null, false, "fixture", false, null, null)), events, participation, mock(PairTermsService.class), mock(DoubleTournamentRegistrationService.class),
                receiptScope, mock(PlayerTelegramReceipts.class),
                messages, delivery, api, new PlayerTelegramMenuProperties(true, true, 42L), contact,
                mock(PlayerTelegramBookings.class), mock(PlayerTelegramTariffs.class), mock(PlayerTelegramEventPayments.class), new LeagueTelegramEntry(
                        new LeagueTelegramProperties(false, null, null, null), messages), "https://padel.example");
        when(store.byUser(123L)).thenReturn(Optional.of(new Connection(42L, 123L, 123L, true)));
        when(store.generation(123L)).thenReturn(Optional.of(GENERATION));
        stubPlayer(PLAYER_ID, "ru", true, "fixture@example.test");
        when(events.overview(PLAYER_ID)).thenReturn(new PlayerEventOverview(List.of(entry(20L)), List.of()));
    }

    private void stubPlayer(long id, String language, boolean active, String email) {
        var profile = new Profile(id, "Fixture", "Player", email, null, null, null, language,
                false, null, active, true, null, null, null);
        when(players.findById(id)).thenReturn(Optional.of(profile));
    }

    private Entry entry(long id) {
        var event = new Event(10L, "Fixture event", TournamentType.CANCHA_ABIERTA,
                TournamentStatus.REGISTRO_ABIERTO, Modalidad.INDIVIDUAL, GenderFormat.MIXTO,
                Nivel.TODOS, start, "Fixture club");
        return new Entry(event, id, 0L, RegistrationStatus.WAITLIST, Mode.INDIVIDUAL, null,
                null, 2, ParticipationStatus.PENDING, List.of(new Participation(requestId, "Fixture Player",
                ParticipationStatus.PENDING, false, List.of(ParticipationAction.CONFIRM))),
                false, false, false, null, List.of(Action.WITHDRAW), List.of(), false);
    }

    private String action(String value) {
        return "m:" + value + ":k:0:" + Long.toString(start.toEpochSecond(), 36) + ":" + TelegramMenuSession.id(GENERATION);
    }

    private void click(String id, String data) {
        assertThat(menu.callback(new Callback(id, new User(123L),
                new Message(8L, new User(999L), new Chat(123L, "private"), "fixture"), data))).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"ru,Мои мероприятия", "es,Mis eventos", "en,My events", "de,Mis eventos"})
    void homeUsesProfileLanguageAndDoesNotOpenParticipationRequests(String language, String label) {
        stubPlayer(PLAYER_ID, language, true, "fixture@example.test");
        assertThat(menu.home("home", 123L)).isTrue();
        verify(delivery).sendOnce(eq("home"), isNull(), isNull(), eq(123L), contains("Fixture Player"),
                argThat(rows -> rows.get(0).get(0).text().equals(label)
                        && rows.stream().flatMap(List::stream).noneMatch(b -> "m:receipts".equals(b.callbackData()))));
        verifyNoInteractions(participation);
    }

    @ParameterizedTest
    @CsvSource({"ru,Связаться с организатором", "es,Contactar al organizador", "en,Contact the organizer"})
    void contactUsesProfileLanguageAndOnlyOpensPersonalChat(String language, String label) {
        stubPlayer(PLAYER_ID, language, true, "fixture@example.test");
        when(contact.url()).thenReturn(Optional.of("https://t.me/fixture_organizer"));
        assertThat(menu.contact("contact", 123L, "ru")).isTrue();
        verify(delivery).sendOnce(eq("contact"), isNull(), isNull(), eq(123L), anyString(),
                argThat(rows -> rows.get(0).get(0).text().equals(label)
                        && rows.get(0).get(0).url().equals("https://t.me/fixture_organizer")
                        && rows.get(0).get(0).callbackData() == null));
        verifyNoInteractions(events, participation);
    }

    @Test void tariffDefaultsAndPilotFailClosedAndFamilyHintUsesExplicitEventIds() {
        var defaults = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("telegram.players.booking.tariffs", PlayerTelegramTariffProperties.class);
        assertThat(defaults.enabled()).isFalse();
        assertThat(defaults.pilotEnabled()).isTrue();
        assertThat(defaults.allows(42L)).isFalse();
        assertThat(defaults.familyHintFor(20L)).isFalse();
        assertThat(new PlayerTelegramTariffProperties(true, true, null, null).allows(42L)).isFalse();
        var pilot = new PlayerTelegramTariffProperties(true, true, 42L, Set.of(20L));
        assertThat(pilot.allows(42L)).isTrue();
        assertThat(pilot.allows(43L)).isFalse();
        assertThat(pilot.familyHintFor(20L)).isTrue();
        assertThat(pilot.familyHintFor(21L)).isFalse();
        assertThat(new PlayerTelegramTariffProperties(true, false, null, null).allows(43L)).isTrue();
    }

    @Test void unconnectedPlayerCanContactOrganizerWithoutLinkingProfile() {
        when(store.byUser(123L)).thenReturn(Optional.empty());
        when(contact.url()).thenReturn(Optional.of("https://t.me/fixture_organizer"));
        assertThat(menu.contact("contact", 123L, "ru")).isTrue();
        verify(delivery).sendOnce(eq("contact"), isNull(), isNull(), eq(123L), contains("личный Telegram"),
                argThat(rows -> rows.size() == 1 && rows.get(0).get(0).text().equals("Связаться с организатором")
                        && rows.get(0).get(0).url().equals("https://t.me/fixture_organizer")));
        verifyNoInteractions(events, participation);
    }

    @Test void unavailableContactExplainsWhereToFindOrganizerWithoutInventingLink() {
        assertThat(menu.contact("contact", 123L, "ru")).isTrue();
        verify(delivery).sendOnce(eq("contact"), isNull(), isNull(), eq(123L),
                contains("Контакты организатора указаны на странице мероприятия"),
                argThat(rows -> rows.stream().flatMap(List::stream).noneMatch(button -> button.url() != null)));
    }

    @Test void emptyEventsIsHelpfulWithoutMutations() {
        when(events.overview(PLAYER_ID)).thenReturn(new PlayerEventOverview(List.of(), List.of()));
        menu.list("empty", 123L);
        verify(delivery).sendOnce(eq("empty"), isNull(), isNull(), eq(123L),
                contains("нет предстоящих"), anyList());
        verifyNoInteractions(participation);
    }

    @Test void eventCardShowsStatusLocalTimeAndOnlyOwnActions() {
        click("view", action("v"));
        verify(delivery).sendOnce(eq("menu:view"), isNull(), isNull(), eq(123L),
                argThat(text -> text.contains("Fixture club") && text.contains("12:00 UTC-03:00")
                        && text.contains("Лист ожидания")),
                argThat(rows -> rows.stream().flatMap(List::stream)
                        .anyMatch(button -> action("c").equals(button.callbackData()))));
        verifyNoInteractions(participation);
    }

    @Test void paginationLimitsFiveChoicesAndRejectsInvalidPage() {
        when(events.overview(PLAYER_ID)).thenReturn(new PlayerEventOverview(IntStream.range(20, 27)
                .mapToObj(this::entry).toList(), List.of()));
        menu.list("page", 123L);
        verify(delivery).sendOnce(eq("page"), isNull(), isNull(), eq(123L), anyString(),
                argThat(rows -> rows.size() == 7 && rows.get(5).get(0).callbackData().equals("m:events:1")));
        click("badpage", "m:events:-1");
        verify(delivery).sendOnce(eq("menu:badpage:unavailable"), isNull(), isNull(), eq(123L), anyString(), anyList());
    }

    @Test void withdrawalNeedsSeparateConfirmationAndKeepOnlyReads() {
        click("ask", action("w"));
        verify(events, never()).withdrawTelegram(anyLong(), anyLong(), anyLong(), anyLong());
        verify(delivery).sendOnce(eq("menu:ask"), isNull(), isNull(), eq(123L), contains("Отменить"),
                argThat(rows -> rows.get(0).get(0).callbackData().equals(action("x"))
                        && rows.get(1).get(0).callbackData().equals(action("v"))));
        click("keep", action("v"));
        verify(events, never()).withdrawTelegram(anyLong(), anyLong(), anyLong(), anyLong());
        click("yes", action("x"));
        verify(events).withdrawTelegram(PLAYER_ID, 20L, 0L, start.toEpochSecond());
    }

    @Test void confirmationUsesExistingRequestAndStaleOrChangedSessionCannotAct() {
        when(participation.confirmTelegram(requestId, PLAYER_ID, start.toEpochSecond())).thenReturn(
                new PlayerParticipation.Review(requestId, 10L, "Fixture event", "Fixture Player",
                        ParticipationStatus.CONFIRMED, false, false, false, false, false));
        click("confirm", action("c"));
        verify(participation).confirmTelegram(requestId, PLAYER_ID, start.toEpochSecond());
        when(store.generation(123L)).thenReturn(Optional.of(
                new PlayerTelegramConnections.Generation(42, 123, GENERATION.linkedAt().plusHours(1))));
        click("old-link", action("x"));
        verify(events, never()).withdrawTelegram(anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test void oldRegistrationVersionRescheduleAndForeignIdCannotWithdraw() {
        click("old-version", action("x").replace(":k:0:", ":k:1:"));
        click("foreign", action("x").replace(":k:0:", ":z:0:"));
        click("rescheduled", action("x").replace(Long.toString(start.toEpochSecond(), 36), "1"));
        verify(events, never()).withdrawTelegram(anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test void disconnectedInactiveAndGuestCannotUsePersonalMenu() {
        stubPlayer(PLAYER_ID, "ru", false, "fixture@example.test");
        assertThat(menu.home("inactive", 123L)).isFalse();
        stubPlayer(PLAYER_ID, "ru", true, "fixture@1padel.guest");
        assertThat(menu.home("guest", 123L)).isFalse();
        when(store.byUser(123L)).thenReturn(Optional.empty());
        click("disconnected", "m:events:0");
        verify(delivery).sendOnce(eq("menu:disconnected"), isNull(), isNull(), eq(123L),
                anyString(), argThat(rows -> rows.get(0).get(0).url().equals("https://padel.example/telegram/join")));
        verifyNoInteractions(events);
    }

    @Test void malformedUnknownAndReceiptOutsidePilotDoNotMutateAnything() {
        click("bad", "m:x:broken:0:1:" + TelegramMenuSession.id(GENERATION));
        click("unknown", "m:unknown");
        click("receipts", "m:receipts");
        assertThat(menu.callback(new Callback("legacy", new User(123L), null, "c:existing"))).isFalse();
        verifyNoInteractions(participation);
        verify(events, never()).withdrawTelegram(anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test void menuIsDisabledByDefaultAndEmptyPilotCannotAdmitAnyone() {
        var bound = new Binder(new MapConfigurationPropertySource(Map.of("telegram.players.menu.enabled", "true")))
                .bind("telegram.players.menu", PlayerTelegramMenuProperties.class).orElseThrow(IllegalStateException::new);
        assertThat(new PlayerTelegramMenuProperties(false, false, null).allows(42L)).isFalse();
        assertThat(bound.pilotEnabled()).isTrue();
        assertThat(bound.allows(42L)).isFalse();
        assertThat(new PlayerTelegramMenuProperties(true, true, 42L).allows(42L)).isTrue();
        assertThat(new PlayerTelegramMenuProperties(true, true, 42L).allows(99L)).isFalse();
        assertThat(new PlayerTelegramMenuProperties(true, false, null).allows(99L)).isTrue();
        var booking = new Binder(new MapConfigurationPropertySource(Map.of("telegram.players.booking.enabled", "true")))
                .bind("telegram.players.booking", PlayerTelegramBookingProperties.class).orElseThrow(IllegalStateException::new);
        assertThat(booking.pilotEnabled()).isTrue();
        assertThat(booking.allows(42L)).isFalse();
        assertThat(new PlayerTelegramBookingProperties(false, false, null).allows(42L)).isFalse();
        assertThat(new PlayerTelegramBookingProperties(true, true, 42L).allows(42L)).isTrue();
        assertThat(new PlayerTelegramBookingProperties(true, true, 42L).allows(99L)).isFalse();
    }

    @Test void emptyBookingCatalogHasClearReturnWithoutRegistration() {
        var service = mock(PlayerTelegramBookingService.class);
        var profile = mock(PlayerProfiles.Profile.class);
        when(profile.locale()).thenReturn(Locale.forLanguageTag("ru"));
        when(service.actor(123L)).thenReturn(Optional.of(profile));
        when(service.page(123L, PlayerTelegramBookingService.Category.CANCHA, 0))
                .thenReturn(new PlayerTelegramBookingService.Page(List.of(), 0, 1));
        var booking = TelegramDialogConfiguration.playerTelegramBookings(service, mock(PlayerTelegramTariffs.class), mock(PlayerTelegramPaymentInstructions.class), mock(PlayerTelegramReceipts.class), new PlayerTelegramBookingProperties(true, true, 42L),
                messages, delivery, api, mock(PlayerTelegramBookingTracking.class), "https://padel.example");
        booking.callback(new Callback("empty", new User(123L), new Message(8L, new User(999L),
                new Chat(123L, "private"), "fixture"), "b:l:CANCHA:0"));
        verify(delivery).sendOnce(eq("booking:empty"), isNull(), isNull(), eq(123L), contains("Пока нет ближайших"),
                argThat(rows -> rows.size() == 1 && rows.get(0).get(0).callbackData().equals("b:home")));
        verify(service, never()).register(anyLong(), anyLong(), anyLong(), anyString());
    }

    @Test void bookingPagesKeepCategoryAndOfferBothDirectionsWithoutMutation() {
        var service = mock(PlayerTelegramBookingService.class);
        var profile = mock(PlayerProfiles.Profile.class);
        when(profile.locale()).thenReturn(Locale.forLanguageTag("en"));
        when(service.actor(123L)).thenReturn(Optional.of(profile));
        var event = mock(PublicTournamentCatalog.Event.class);
        when(event.id()).thenReturn(10L);
        when(event.nombre()).thenReturn("Fixture");
        when(event.fechaInicio()).thenReturn(LocalDate.of(2030, 12, 1));
        when(event.horaInicio()).thenReturn(LocalTime.NOON);
        when(service.page(123L, PlayerTelegramBookingService.Category.INDIVIDUAL, 1))
                .thenReturn(new PlayerTelegramBookingService.Page(List.of(event), 1, 3));
        var booking = TelegramDialogConfiguration.playerTelegramBookings(service, mock(PlayerTelegramTariffs.class), mock(PlayerTelegramPaymentInstructions.class), mock(PlayerTelegramReceipts.class), new PlayerTelegramBookingProperties(true, true, 42L),
                messages, delivery, api, mock(PlayerTelegramBookingTracking.class), "https://padel.example");
        booking.callback(new Callback("page", new User(123L), new Message(8L, new User(999L),
                new Chat(123L, "private"), "fixture"), "b:l:INDIVIDUAL:1"));
        verify(delivery).sendOnce(eq("booking:page"), isNull(), isNull(), eq(123L), contains("page 2 of 3"),
                argThat(rows -> rows.stream().flatMap(List::stream).map(Button::callbackData).toList()
                        .containsAll(List.of("b:v:a", "b:l:INDIVIDUAL:0", "b:l:INDIVIDUAL:2", "b:tournaments"))));
        verify(service, never()).register(anyLong(), anyLong(), anyLong(), anyString());
    }

    @Test void failedBookingKeepsAttemptAndTechnicalOutcomeWithoutInventingSuccess() {
        var service = mock(PlayerTelegramBookingService.class);
        var tracking = mock(PlayerTelegramBookingTracking.class);
        var profile = mock(PlayerProfiles.Profile.class);
        when(profile.id()).thenReturn(42L);
        when(profile.locale()).thenReturn(Locale.ENGLISH);
        when(service.actor(123L)).thenReturn(Optional.of(profile));
        when(service.register(123L, 10L, 1L, "signed"))
                .thenThrow(new DataAccessResourceFailureException("fixture"));
        var booking = TelegramDialogConfiguration.playerTelegramBookings(service, mock(PlayerTelegramTariffs.class), mock(PlayerTelegramPaymentInstructions.class), mock(PlayerTelegramReceipts.class), new PlayerTelegramBookingProperties(true, false, null),
                messages, delivery, api, tracking, "https://padel.example");
        assertThatThrownBy(() -> booking.callback(new Callback("failure", new User(123L),
                new Message(8L, new User(999L), new Chat(123L, "private"), "fixture"), "b:r:a:1:signed")))
                .isInstanceOf(DataAccessResourceFailureException.class);
        verify(tracking).observe("booking:failure", 42L,
                Step.ATTEMPT, Reason.NONE);
        verify(tracking).observe("booking:failure", 42L,
                Step.OUTCOME, Reason.TECHNICAL_ERROR);
        verifyNoMoreInteractions(tracking);
        verifyNoInteractions(delivery);
    }

    @Test void savedConnectionOfAnotherPlayerCannotOpenTheMenuDuringPilot() {
        when(store.byUser(789L)).thenReturn(Optional.of(new Connection(99L, 789L, 789L, true)));
        stubPlayer(99L, "es", true, "other@example.test");
        assertThat(menu.home("other", 789L)).isFalse();
        assertThat(menu.list("other-events", 789L)).isFalse();
        verifyNoInteractions(events, delivery);
    }
}
