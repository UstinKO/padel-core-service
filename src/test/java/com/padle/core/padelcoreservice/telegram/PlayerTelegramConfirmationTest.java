package com.padle.core.padelcoreservice.telegram;

import com.padle.core.padelcoreservice.config.LeagueTelegramProperties;
import com.padle.core.padelcoreservice.league.LeagueTelegramEntry;
import com.padle.core.padelcoreservice.league.LeagueOperations;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.integrations.telegram.StoredPlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramApi.Chat;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import com.padle.core.application.telegram.PlayerTelegramApi.Result;
import com.padle.core.application.telegram.PlayerTelegramApi.Update;
import com.padle.core.application.telegram.PlayerTelegramApi.User;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.PlayerParticipation.Review;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.receipts.ReceiptData.Player;
import com.padle.core.padelcoreservice.service.TournamentParticipationService;
import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerTelegramConfirmationTest {
    private final UUID requestId = UUID.randomUUID();
    private final long start = 1_900_000_000L;
    private final PlayerTelegramApi api = mock(PlayerTelegramApi.class);
    private final PlayerTelegramNotifications notifications = mock(PlayerTelegramNotifications.class);
    private final PlayerTelegramReceipts receipts = mock(PlayerTelegramReceipts.class);
    private final PlayerTelegramDeliveryStore deliveryStore = mock(PlayerTelegramDeliveryStore.class);
    private final PlayerTelegramConnections connections = mock(PlayerTelegramConnections.class);
    private final PlayerTelegramStore store = mock(PlayerTelegramStore.class);
    private final ReceiptStorage players = mock(ReceiptStorage.class);
    private final ParticipationRequestStore requests = mock(ParticipationRequestStore.class);
    private final TournamentParticipationService participation = mock(TournamentParticipationService.class);
    private final PlayerTelegramAccess access = new PlayerTelegramAccess(PlayerTelegramPilotTest.properties(42L, 10L));
    private PlayerTelegramMessages messages;
    private Player player;
    private PlayerTelegramUpdateHandler poller;

    @BeforeEach void setup() {
        var source = new ResourceBundleMessageSource();
        source.setBasename("i18n/messages");
        source.setDefaultEncoding("UTF-8");
        messages = new PlayerTelegramMessages(source);
        player = new Player(42L, Locale.forLanguageTag("ru"), true, false);
        when(api.available()).thenReturn(true);
        when(api.send(anyLong(), anyString(), anyList())).thenReturn(new Result("SENT", 456L));
        when(store.byUser(123L)).thenReturn(Optional.of(new Connection(42L, 123L, 123L, true)));
        when(connections.byUser(123L)).thenReturn(Optional.of(new PlayerTelegramConnections.Connection(42L, 123L, 123L, true)));
        when(players.player(42L)).thenReturn(Optional.of(player));
        when(requests.findTournamentId(requestId)).thenReturn(Optional.of(10L));
        when(participation.confirmTelegram(requestId, player.id(), start)).thenReturn(review(ParticipationStatus.CONFIRMED, false));
        var claimed = new HashSet<String>();
        when(deliveryStore.claim(anyString(), eq(10L), isNull(), eq(123L)))
                .thenAnswer(call -> claimed.add(call.getArgument(0)));
        poller = poller();
    }

    private PlayerTelegramUpdateHandler poller() {
        return poller(new LeagueTelegramProperties(false, null, null, null));
    }

    private PlayerTelegramUpdateHandler poller(LeagueTelegramProperties leagueProperties) {
        var delivery = new StoredPlayerTelegramDelivery(deliveryStore, connections, api, access);
        var confirmation = new PlayerTelegramConfirmation(delivery, api, messages, receipts, notifications);
        ReflectionTestUtils.setField(confirmation, "baseUrl", "https://padel.example");
        return new PlayerTelegramUpdateHandler(api, store, mock(PlayerTelegramLinks.class), players, messages,
                delivery, participation, mock(PlayerTelegramSummary.class), access, requests, confirmation, receipts,
                mock(PlayerTelegramOnboarding.class), mock(PlayerTelegramMenu.class),
                new LeagueTelegramEntry(leagueProperties, messages), mock(LeagueOperations.class));
    }

    @Test void unlinkedViewerCanOpenLeagueEvenWhenTournamentBotIsInPilotMode() {
        var link = URI.create("https://t.me/padel_test_bot/league");
        var handler = poller(new LeagueTelegramProperties(true, link, null, null));
        var viewer = new User(234L, "ru");
        var chat = new Chat(viewer.id(), "private");
        when(deliveryStore.claim("league-menu:16", null, null, chat.id())).thenReturn(true, false);
        var command = new Update(16L, new Message(9L, viewer, chat, "/league"), null);

        handler.handle(command);
        handler.handle(command);
        handler.handle(new Update(17L, new Message(10L, viewer, chat, "/events"), null));

        var title = messages.text("menu.league", Locale.forLanguageTag("ru"));
        verify(api).send(chat.id(), title, List.of(List.of(Button.link(title, link.toString()))));
        verify(api, times(1)).send(eq(chat.id()), anyString(), anyList());
    }

    private Review review(ParticipationStatus status, boolean outdated) {
        return new Review(requestId, 10L, "Fixture event", "Fixture player", status,
                false, false, false, false, outdated);
    }

    private Update callback(String callbackId, long userId, long expectedStart) {
        var message = new Message(8L, new User(999L), new Chat(userId, "private"), "Fixture request");
        return new Update(15L, null, new Callback(callbackId, new User(userId), message,
                "c:" + requestId + ":" + Long.toString(expectedStart, 36)));
    }

    @Test void delegatedConfirmationCannotOfferReceiptsForAnotherRegistration() {
        when(participation.confirmTelegram(requestId, player.id(), start)).thenReturn(
                new Review(requestId, 10L, "Fixture event", "Guest", ParticipationStatus.CONFIRMED,
                        true, false, false, false, false));
        poller.handle(callback("delegated", 123L, start));
        verify(receipts, never()).confirmationActions(anyLong(), anyLong(), any());
        verify(api).send(123L, "Участие в «Fixture event» подтверждено. Отлично, до встречи на корте!", List.of());
    }

    @Test void clinicDeclineButtonRemainsAvailableAfterConfirming() {
        var decline = Button.action("Не смогу", "m:q:7:0:sp:fixture");
        when(notifications.clinicDeclineButton(requestId, 42L, 123L, start, player.locale()))
                .thenReturn(Optional.of(decline));
        poller.handle(callback("clinic", 123L, start));
        verify(api).editKeyboard(123L, 8L, List.of(List.of(
                Button.link("Открыть мероприятие", "https://padel.example/torneo/10"), decline)));
    }

    @Test void confirmsWithPersistentMessageAndOnlyTwoSiteLinksInOriginal() {
        poller.handle(callback("first", 123L, start));
        verify(participation).confirmTelegram(requestId, player.id(), start);
        verify(api).send(123L, "Участие в «Fixture event» подтверждено. Отлично, до встречи на корте!", List.of());
        verify(api).editKeyboard(123L, 8L, List.of(List.of(
                Button.link("Открыть мероприятие", "https://padel.example/torneo/10"),
                Button.link("Не смогу", "https://padel.example/players/dashboard"))));
        verify(api).acknowledge("first", messages.text("confirmed", Locale.forLanguageTag("ru")));
    }

    @Test void confirmedMessageOffersReceiptWhenUploadIsAvailable() {
        var upload = List.of(List.of(Button.action("Отправить чек", "r:abc:0")));
        when(receipts.confirmationActions(10L, 42L, player.locale())).thenReturn(upload);
        poller.handle(callback("receipt", 123L, start));
        verify(api).send(123L, "Участие в «Fixture event» подтверждено. Отлично, до встречи на корте!", upload);
        verify(api).editKeyboard(eq(123L), eq(8L), argThat(rows -> rows.stream().flatMap(List::stream)
                .noneMatch(button -> button.callbackData() != null && button.callbackData().startsWith("r:"))));
    }

    @Test void anotherCallbackAndRestartRepairKeyboardWithoutDuplicatingTheReceipt() {
        poller.handle(callback("first", 123L, start));
        poller().handle(callback("second", 123L, start));
        verify(api, times(1)).send(anyLong(), anyString(), anyList());
        verify(api, times(2)).editKeyboard(eq(123L), eq(8L), anyList());
        verify(deliveryStore, times(2)).claim("confirmed:" + requestId + ":" + start + ":42", 10L, null, 123L);
    }

    @Test void uncertainReceiptDoesNotRepeatOrPreventKeyboardUpdate() {
        when(api.send(anyLong(), anyString(), anyList())).thenReturn(new Result("UNKNOWN", null));
        poller.handle(callback("first", 123L, start));
        poller().handle(callback("second", 123L, start));
        verify(api, times(1)).send(anyLong(), anyString(), anyList());
        verify(api, times(2)).editKeyboard(eq(123L), eq(8L), anyList());
        verify(deliveryStore).finish("confirmed:" + requestId + ":" + start + ":42",
                new PlayerTelegramDeliveryStore.Outcome("UNKNOWN", null));
    }

    @Test void staleCycleOrUnconfirmedReviewCannotProduceSuccessFeedback() {
        when(participation.confirmTelegram(requestId, player.id(), start))
                .thenReturn(review(ParticipationStatus.CONFIRMED, true), review(ParticipationStatus.PENDING, false));
        poller.handle(callback("stale", 123L, start));
        poller.handle(callback("pending", 123L, start));
        verify(api, never()).send(anyLong(), anyString(), anyList());
        verify(api, never()).editKeyboard(anyLong(), anyLong(), anyList());
    }

    @Test void rescheduledOrRejectedCallbackCannotProduceSuccessFeedback() {
        when(participation.confirmTelegram(requestId, player.id(), start - 60))
                .thenThrow(new AccountException(HttpStatus.CONFLICT, "PARTICIPATION_RESPONSE_UNAVAILABLE"));
        poller.handle(callback("rescheduled", 123L, start - 60));
        verify(api).acknowledge("rescheduled", messages.text("unavailable", player.locale()));
        verify(api, never()).send(anyLong(), anyString(), anyList());
        verify(api, never()).editKeyboard(anyLong(), anyLong(), anyList());
    }

    @Test void otherPlayerOrEventCannotChangeParticipationOrMessages() {
        when(store.byUser(789L)).thenReturn(Optional.of(new Connection(99L, 789L, 789L, true)));
        when(players.player(99L)).thenReturn(Optional.of(new Player(99L, Locale.forLanguageTag("es"), true, false)));
        poller.handle(callback("stranger", 789L, start));
        when(requests.findTournamentId(requestId)).thenReturn(Optional.of(11L));
        poller.handle(callback("other-event", 123L, start));
        verifyNoInteractions(participation);
        verify(api, never()).send(anyLong(), anyString(), anyList());
        verify(api, never()).editKeyboard(anyLong(), anyLong(), anyList());
    }

    @ParameterizedTest
    @CsvSource({"es,Participación confirmada en Fixture event. Genial,No puedo",
                "ru,Участие в «Fixture event» подтверждено. Отлично,Не смогу",
                "en,Your participation in Fixture event is confirmed. Great,Cannot attend"})
    void successAndCancellationLabelFollowThePlayerLocale(String language, String prefix, String cancel) {
        player = new Player(42L, Locale.forLanguageTag(language), true, false);
        when(players.player(42L)).thenReturn(Optional.of(player));
        poller.handle(callback("localized", 123L, start));
        verify(api).send(eq(123L), startsWith(prefix), eq(List.of()));
        assertThat(messages.text("cancel", player.locale())).isEqualTo(cancel);
    }
}
