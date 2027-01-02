package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramConnections.Connection;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore.Outcome;
import com.padle.core.application.telegram.TelegramNotifications;
import com.padle.core.application.telegram.TelegramParticipationCoordinator;
import com.padle.core.application.telegram.TelegramParticipationData;
import com.padle.core.application.telegram.TelegramParticipationData.Event;
import com.padle.core.application.telegram.TelegramParticipationData.Player;
import com.padle.core.application.telegram.TelegramParticipationData.Registration;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.mapper.OwnerPrincipalMapperImpl;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.telegram.TelegramConfirmationModels.*;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.web.telegram.TelegramCampaignWebMapperImpl;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.SimpleTransactionStatus;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TelegramConfirmationComposerTest {
    private final TelegramParticipationData data = mock(TelegramParticipationData.class);
    private final TournamentAccessService rights = mock(TournamentAccessService.class);
    private final PlayerTelegramAccess access = mock(PlayerTelegramAccess.class);
    private final PlayerTelegramApi api = mock(PlayerTelegramApi.class);
    private final TelegramParticipationCoordinator participation = mock(TelegramParticipationCoordinator.class);
    private final PlayerTelegramConnections store = mock(PlayerTelegramConnections.class);
    private final PlayerTelegramDeliveryStore deliveries = mock(PlayerTelegramDeliveryStore.class);
    private final PlayerTelegramDelivery delivery = mock(PlayerTelegramDelivery.class);
    private final PlayerTelegramMessages messages = mock(PlayerTelegramMessages.class);
    private final TelegramNotifications notifications = new TelegramNotifications(data,
            mock(InternalClubReadPort.class), participation, store, deliveries, messages, delivery, access, mock(TelegramNotifications.ReceiptButtons.class), "https://padel.example", playerId -> true);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TelegramCampaignWebMapperImpl mapper = new TelegramCampaignWebMapperImpl();
    private final TelegramConfirmationComposer composer = new TelegramConfirmationComposer(data,
            new TelegramManagementAccessAdapter(rights, new OwnerPrincipalMapperImpl()), access, api, participation, notifications, transactions, mapper);
    private final Owner owner = Owner.builder().id(1L).build();
    private final PlayerPadel player = PlayerPadel.builder().id(2L).nombre("Игрок").apellido("Тест").email("fixture@example.test").activo(true).preferredLocale("ru").build();
    private Tournament event;
    private TournamentRegistration row;
    private Optional<Request> current = Optional.empty();

    @BeforeEach void setup() {
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        event = Tournament.builder().id(10L).nombre("Турнир").clubId(3L).fechaInicio(LocalDate.now().plusDays(1)).horaInicio(LocalTime.NOON).timeZone("UTC").isActive(true).estado(TournamentStatus.PUBLICADO).build();
        row = TournamentRegistration.builder().id(20L).player(player).tournament(event).isActive(true).status(RegistrationStatus.CONFIRMED).build();
        when(data.event(10L)).thenAnswer(call -> Optional.of(event()));
        when(data.lockEvent(10L)).thenAnswer(call -> Optional.of(event()));
        when(data.registrations(10L)).thenAnswer(call -> List.of(registration()));
        when(data.registration(20L)).thenAnswer(call -> Optional.of(registration()));
        when(api.available()).thenReturn(true);
        when(access.allowsEvent(10L)).thenReturn(true);
        when(access.allowsPlayer(anyLong())).thenReturn(true);
        when(store.connection(2L)).thenReturn(Optional.of(new Connection(2L, 4L, 4L, true)));
        when(store.generation(4L)).thenReturn(Optional.of(new PlayerTelegramConnections.Generation(2, 4, OffsetDateTime.parse("2026-01-01T12:00:00Z"))));
        when(participation.current(any())).thenAnswer(call -> current);
        when(participation.recipient(any(), any())).thenReturn(Optional.of(2L));
        when(data.player(2L)).thenAnswer(call -> Optional.of(registration().player()));
        when(messages.eventName(anyString(), any())).thenReturn("Турнир");
        when(messages.text(eq("request"), any(), any(Object[].class))).thenReturn("Исходный текст");
        when(participation.request(10L, mapper.account(owner))).thenAnswer(call -> {
            current = Optional.of(new Request(UUID.randomUUID(), 20L, 0, null, Trigger.ORGANIZER,
                    ParticipationStatus.PENDING, OffsetDateTime.now().plusDays(7), null));
            return List.of(20L);
        });
    }

    private Event event() {
        return new Event(event.getId(), event.getNombre(), event.getClubId(), event.getFechaHoraInicioCompleta(),
                event.getTimeZone(), event.getIsActive(), Boolean.TRUE.equals(event.getTestTournament()), event.getEstado(), false, false);
    }

    private Registration registration() {
        var registeredPlayer = row.getPlayer();
        return new Registration(row.getId(), row.getCancellationVersion(),
                new Player(registeredPlayer.getId(), registeredPlayer.getNombreCompleto(), registeredPlayer.getLocale(),
                        registeredPlayer.isActivo(), registeredPlayer.isGuestAccount()),
                row.getPairBookedBy(), row.getIsActive(), row.isConfirmed(), event());
    }

    @Test void previewDoesNotSendOrOpenParticipationRequests() {
        var preview = composer.preview(10L, owner);
        assertThat(preview.messages()).singleElement().satisfies(message -> {
            assertThat(message.language()).isEqualTo("ru");
            assertThat(message.text()).isEqualTo("Исходный текст");
        });
        verifyNoInteractions(delivery);
        verify(participation, never()).request(anyLong(), any());
    }

    @Test void sendsEditedTextWithExistingConfirmButtonAndConsumesDraft() {
        var preview = composer.preview(10L, owner);
        var command = command(preview, "Изменено <b>обычный текст</b>\nДополнение");
        composer.send(10L, owner, command);
        var ordered = inOrder(transactions, delivery);
        ordered.verify(transactions).commit(any());
        ordered.verify(delivery).sendOnce(anyString(), eq(10L), eq(20L), eq(4L), eq(command.messages().get(0).text()),
                argThat(buttons -> buttons.stream().flatMap(List::stream).anyMatch(button -> button.callbackData() != null && button.callbackData().startsWith("c:"))));
        assertThatThrownBy(() -> composer.send(10L, owner, command)).isInstanceOf(AccountException.class);
        verify(participation, times(1)).request(10L, mapper.account(owner));
    }

    @Test void rejectsAnotherAuthorAndInjectedOrDuplicateRegistrationBeforeAnyWrite() {
        var preview = composer.preview(10L, owner);
        assertThatThrownBy(() -> composer.send(10L, Owner.builder().id(9L).build(), command(preview, "Текст")))
                .isInstanceOf(AccountException.class);
        assertThatThrownBy(() -> composer.send(10L, owner, new Send(preview.draftId(), true, List.of(new Edit(99L, "Текст")))))
                .isInstanceOf(AccountException.class);
        assertThatThrownBy(() -> composer.send(10L, owner, new Send(preview.draftId(), true, List.of(new Edit(20L, "A"), new Edit(20L, "B")))))
                .isInstanceOf(AccountException.class);
        verify(participation, never()).request(anyLong(), any());
        verifyNoInteractions(delivery);
    }

    @Test void disconnectAndRelinkToTheSameTelegramInvalidatePreview() {
        var preview = composer.preview(10L, owner);
        when(store.generation(4L)).thenReturn(Optional.of(new PlayerTelegramConnections.Generation(2, 4, OffsetDateTime.parse("2026-01-02T12:00:00Z"))));
        assertThatThrownBy(() -> composer.send(10L, owner, command(preview, "Текст"))).isInstanceOf(AccountException.class);
        verify(participation, never()).request(anyLong(), any());
    }

    @Test void changedRegistrationAndResponseInvalidatePreview() {
        var preview = composer.preview(10L, owner);
        row.setCancellationVersion(1L);
        assertThatThrownBy(() -> composer.send(10L, owner, command(preview, "Текст"))).isInstanceOf(AccountException.class);
        row = TournamentRegistration.builder().id(20L).player(player).tournament(event).isActive(true).status(RegistrationStatus.CONFIRMED).build();
        current = Optional.of(new Request(UUID.randomUUID(), 20L, 0, null, Trigger.ORGANIZER,
                ParticipationStatus.CONFIRMED, OffsetDateTime.now().plusDays(1), null));
        assertThatThrownBy(() -> composer.send(10L, owner, command(preview, "Текст"))).isInstanceOf(AccountException.class);
        verifyNoInteractions(delivery);
    }

    @Test void doesNotOfferAnotherSendForRecordedUnknownOrFailedDelivery() {
        when(deliveries.deliveryResult(anyString())).thenReturn(Optional.of(new Outcome("UNKNOWN", null)));
        assertThat(composer.preview(10L, owner).messages()).isEmpty();
    }

    @Test void commitFailureCannotDispatchMessages() {
        var preview = composer.preview(10L, owner);
        doThrow(new TransactionSystemException("fixture"))
                .when(transactions).commit(any());
        assertThatThrownBy(() -> composer.send(10L, owner, command(preview, "Edited")))
                .isInstanceOf(TransactionSystemException.class);
        verifyNoInteractions(delivery);
    }

    @Test void emptyOversizeAndUnconfirmedMessagesCannotOpenRequests() {
        var preview = composer.preview(10L, owner);
        for (var text : List.of(" ", "x".repeat(4097))) {
            assertThatThrownBy(() -> composer.send(10L, owner, command(preview, text))).isInstanceOf(AccountException.class);
        }
        assertThatThrownBy(() -> composer.send(10L, owner, new Send(preview.draftId(), false, List.of(new Edit(20L, "Текст")))))
                .isInstanceOf(AccountException.class);
        verify(participation, never()).request(anyLong(), any());
    }

    private Send command(Preview preview, String text) {
        return new Send(preview.draftId(), true, List.of(new Edit(20L, text)));
    }
}
