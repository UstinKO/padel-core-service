package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramApi.Chat;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import com.padle.core.application.telegram.PlayerTelegramApi.User;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.*;
import com.padle.core.padelcoreservice.config.PlayerTelegramMenuProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.application.registration.PlayerParticipation;
import com.padle.core.application.registration.PlayerEventOverview;
import com.padle.core.application.registration.PlayerEventOverview.*;
import com.padle.core.padelcoreservice.receipts.ReceiptRegistrations;
import com.padle.core.padelcoreservice.service.PlayerEventsService;
import com.padle.core.padelcoreservice.service.PairTermsService;
import com.padle.core.padelcoreservice.service.DoubleTournamentRegistrationService;
import com.padle.core.padelcoreservice.service.TournamentParticipationService;
import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerTelegramMenuTest {
    private final PlayerTelegramStore store = mock(PlayerTelegramStore.class);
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

    @BeforeEach void setup() {
        var source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        menu = new PlayerTelegramMenu(store, players,
                new PlayerTelegramAccess(new PlayerTelegramProperties(true, "OnePadelFixtureBot", false, 24, 3,
                        null, null, false, "fixture", false, null, null)), events, participation, mock(PairTermsService.class), mock(DoubleTournamentRegistrationService.class),
                receiptScope, mock(PlayerTelegramReceipts.class),
                new PlayerTelegramMessages(source), delivery, api, new PlayerTelegramMenuProperties(true, true, 42L), contact);
        ReflectionTestUtils.setField(menu, "baseUrl", "https://padel.example");
        when(store.byUser(123L)).thenReturn(Optional.of(new Connection(42L, 123L, 123L, true)));
        when(store.menuSession(123L)).thenReturn(Optional.of("session12345"));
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
        return "m:" + value + ":k:0:" + Long.toString(start.toEpochSecond(), 36) + ":session12345";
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
        when(store.menuSession(123L)).thenReturn(Optional.of("new-session"));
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
        click("bad", "m:x:broken:0:1:session12345");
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
    }

    @Test void savedConnectionOfAnotherPlayerCannotOpenTheMenuDuringPilot() {
        when(store.byUser(789L)).thenReturn(Optional.of(new Connection(99L, 789L, 789L, true)));
        stubPlayer(99L, "es", true, "other@example.test");
        assertThat(menu.home("other", 789L)).isFalse();
        assertThat(menu.list("other-events", 789L)).isFalse();
        verifyNoInteractions(events, delivery);
    }
}
