package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.receipts.ReceiptData;
import com.padle.core.application.receipts.ReceiptData.*;
import com.padle.core.application.receipts.ReceiptIntake;
import com.padle.core.application.receipts.ReceiptRegistrations;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.receipts.ReceiptStore;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramApi.Chat;
import com.padle.core.application.telegram.PlayerTelegramApi.Document;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import com.padle.core.application.telegram.PlayerTelegramApi.User;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramOrganizerContact;
import com.padle.core.integrations.telegram.PlayerTelegramFiles;
import com.padle.core.integrations.telegram.PlayerTelegramReceipts;
import com.padle.core.padelcoreservice.config.PlayerTelegramMenuProperties;
import com.padle.core.padelcoreservice.receipts.*;
import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.support.ResourceBundleMessageSource;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlayerTelegramReceiptsTest {
    private final ReceiptRegistrations registrations = mock(ReceiptRegistrations.class);
    private final ReceiptStore receipts = mock(ReceiptStore.class);
    private final ReceiptIntake intake = mock(ReceiptIntake.class);
    private final PlayerTelegramConnections connections = mock(PlayerTelegramConnections.class);
    private final ReceiptStorage storage = mock(ReceiptStorage.class);
    private final PlayerTelegramFiles files = mock(PlayerTelegramFiles.class);
    private final PlayerTelegramApi api = mock(PlayerTelegramApi.class);
    private final PlayerTelegramMenuProperties menu = mock(PlayerTelegramMenuProperties.class);
    private final PlayerTelegramAccess access = mock(PlayerTelegramAccess.class);
    private final PlayerTelegramOrganizerContact contact = mock(PlayerTelegramOrganizerContact.class);
    private final PlayerTelegramDelivery delivery = mock(PlayerTelegramDelivery.class);
    private final PlayerPadel player = PlayerPadel.builder().id(42L).nombre("Учебный").apellido("Игрок")
            .email("fixture@example.test").activo(true).preferredLocale("ru").build();
    private final UUID uploadId = UUID.randomUUID();
    private PlayerTelegramReceipts handler;
    @BeforeEach void setup() {
        var source = new ResourceBundleMessageSource(); source.setBasename("i18n/messages"); source.setDefaultEncoding("UTF-8");
        handler = new PlayerTelegramReceipts(registrations,receipts,intake,connections,storage,files,api,delivery,
                new PlayerTelegramMessages(source), menu::allows, access, mock(PlayerTelegramOrganizerContact.class));
        when(registrations.enabled()).thenReturn(true);
        when(registrations.canUpload(any(), eq(42L))).thenReturn(true);
        when(connections.byUser(123)).thenReturn(Optional.of(new PlayerTelegramConnections.Connection(42,123,123,true)));
        when(connections.connection(42)).thenReturn(Optional.of(new PlayerTelegramConnections.Connection(42,123,123,true)));
        when(storage.player(42L)).thenReturn(Optional.of(new Player(42L, player.getLocale(), true, false)));
    }
    private TournamentRegistration row(long id, String name) {
        return TournamentRegistration.builder().id(id).player(player).cancellationVersion(0L)
                .tournament(Tournament.builder().id(id+10).nombre(name).fechaInicio(LocalDate.of(2030,1,1)).horaInicio(LocalTime.NOON).build()).build();
    }
    private Registration choiceRow(TournamentRegistration row) {
        return new Registration(row.getId(), row.getCancellationVersion(), row.getPlayer().getId(), row.getTournament().getId(),
                row.getTournament().getNombre(), row.getTournament().getFechaHoraInicioCompleta(), true, false,
                true, com.padle.core.application.registration.RegistrationStatus.CONFIRMED, true,
                com.padle.core.application.tournament.TournamentStatus.FINALIZADO, "UTC", 120, null);
    }
    private List<List<Button>> buttons(TournamentRegistration row, long recipient) {
        return handler.buttons(new RegistrationRef(row.getId(), row.getCancellationVersion(), row.getPlayer().getId(),
                row.getTournament().getId()), recipient, player.getLocale());
    }
    private Callback choose(long registration) {
        return new Callback("fixture-callback",new User(123),new Message(5,new User(99),new Chat(123,"private"),"choose"),
                "q:"+uploadId.toString().replace("-","")+":"+Long.toString(registration,36)+":0");
    }
    @Test void confirmationOffersCashWithReceiptAndNavigationOnlyWhenAllowed() {
        var ref = new RegistrationRef(100, 0, 42, 110);
        when(storage.registrationForPlayer(110, 42)).thenReturn(Optional.of(ref));
        when(menu.allows(42L)).thenReturn(true);
        when(access.allowsPlayer(42L)).thenReturn(true);
        when(contact.url()).thenReturn(Optional.of("https://t.me/fixture_contact"));
        var actions = handler.confirmationActions(110, 42, player.getLocale());
        assertThat(actions.stream().flatMap(List::stream).map(Button::text)).contains(
                "Отправить чек", "Оплачу наличными", "Мои мероприятия", "Связаться с организатором");
        when(registrations.canUpload(ref, 42)).thenReturn(false);
        assertThat(handler.confirmationActions(110, 42, player.getLocale()).stream()
                .flatMap(List::stream).map(Button::callbackData)).doesNotContain("r:2s:0", "cash:2s:0");
    }

    @Test void cashChoiceOnlyRepliesWithoutChangingPaymentsOrCreatingAReceipt() {
        var row = choiceRow(row(100, "Событие А"));
        when(intake.chooseCash(42, 123, 100, 0)).thenReturn(row);
        var callback = new Callback("cash", new User(123),
                new Message(5, new User(99), new Chat(123, "private"), "confirmed"), "cash:2s:0");
        handler.callback(callback);
        verify(delivery).sendOnce(eq("receipt-cash:cash"), isNull(), isNull(), eq(123L),
                contains("наличными на месте"), anyList());
        verifyNoInteractions(files, receipts);
    }

    @Test void staleCashChoiceDoesNotAcknowledgePaymentIntent() {
        when(intake.chooseCash(42, 123, 100, 0)).thenThrow(ReceiptRegistrations.unavailable());
        handler.callback(new Callback("stale-cash", new User(123),
                new Message(5, new User(99), new Chat(123, "private"), "confirmed"), "cash:2s:0"));
        verify(delivery).sendOnce(startsWith("receipt-error:"), isNull(), isNull(), eq(123L), anyString(), anyList());
        verifyNoInteractions(files, receipts);
    }

    @Test void evenAnUnsolicitedFileWithOneEventRequiresAnExplicitChoiceBeforeDownload() {
        var row = row(100,"Событие А");
        when(registrations.choices(42)).thenReturn(List.of(choiceRow(row)));
        when(intake.receive(7,42,123,"fixture-file",Optional.empty())).thenReturn(new Upload(uploadId,42,123,"fixture-file",null,false));
        handler.message(7,new Message(1,new User(123),new Chat(123,"private"),null,List.of(),
                new Document("fixture-file","application/pdf",100L)));
        verifyNoInteractions(files);
        verify(intake,never()).attach(any(),anyLong(),anyLong(),anyLong(),anyLong(),any());
        @SuppressWarnings("unchecked") ArgumentCaptor<List<List<Button>>> buttons = ArgumentCaptor.forClass(List.class);
        verify(delivery).sendOnce(eq("receipt-choice:7"),isNull(),isNull(),eq(123L),anyString(),buttons.capture());
        assertThat(buttons.getValue()).singleElement().satisfies(rowButtons ->
                assertThat(rowButtons.get(0).callbackData()).isEqualTo(choose(100).data()));
    }
    @Test void aForeignOrExpiredUploadCannotTriggerAFileDownload() {
        when(receipts.upload(uploadId,42,123,false)).thenThrow(ReceiptRegistrations.unavailable());
        handler.callback(choose(100));
        verifyNoInteractions(files,intake);
        verify(delivery).sendOnce(startsWith("receipt-error:"),isNull(),isNull(),eq(123L),anyString(),eq(List.of()));
    }
    @Test void aSuccessfulChoiceAttachesToTheChosenCycleAndRemovesItsSelectionButtons() {
        when(menu.allows(42L)).thenReturn(true);
        when(access.allowsPlayer(42L)).thenReturn(true);
        var row = row(100,"Событие А");
        var receiptId = UUID.randomUUID();
        when(receipts.upload(uploadId,42,123,false)).thenReturn(new Upload(uploadId,42,123,"fixture-file",null,false));
        when(registrations.require(100,42,0)).thenReturn(choiceRow(row));
        when(registrations.requireUpload(100,42,0)).thenReturn(choiceRow(row));
        var file = new ReceiptData.File("application/pdf",new byte[]{1});
        when(files.download("fixture-file")).thenReturn(file);
        when(intake.attach(uploadId,42,123,100,0,file)).thenReturn(new Receipt(receiptId,100,0,42,"Игрок","Событие А",
                "application/pdf",State.PENDING,OffsetDateTime.now(),null,null,null,true));
        handler.callback(choose(100));
        verify(intake).attach(uploadId,42,123,100,0,file);
        verify(delivery).sendOnce(eq("receipt-received:"+uploadId),isNull(),isNull(),eq(123L),contains("на проверку"),
                argThat(rows -> rows.stream().flatMap(List::stream).map(Button::callbackData).toList()
                        .equals(List.of("m:events:0", "m:home"))));
        verify(api).editKeyboard(123,5,List.of());
    }
    @Test void unsupportedDocumentsAreExplainedWithoutPersistingOrDownloadingThem() {
        handler.message(8,new Message(1,new User(123),new Chat(123,"private"),null,List.of(),
                new Document("fixture-file","text/html",100L)));
        verifyNoInteractions(files,intake);
        verify(delivery).sendOnce(eq("receipt-invalid:8"),isNull(),isNull(),eq(123L),contains("JPEG/PNG"),eq(List.of()));
    }
    @Test void menuNavigationDoesNotExpandTheMenuPilotOrGeneralPlayerAccess() {
        handler.message(10, new Message(1, new User(123), new Chat(123, "private"), "/receipts"));
        verify(delivery).sendOnce(eq("receipt-help:10"), isNull(), isNull(), eq(123L), anyString(), eq(List.of()));
        when(menu.allows(42L)).thenReturn(true);
        handler.message(11, new Message(1, new User(123), new Chat(123, "private"), "/receipts"));
        verify(delivery).sendOnce(eq("receipt-help:11"), isNull(), isNull(), eq(123L), anyString(), eq(List.of()));
        when(access.allowsPlayer(42L)).thenReturn(true);
        handler.message(12, new Message(1, new User(123), new Chat(123, "private"), "/receipts"));
        verify(delivery).sendOnce(eq("receipt-help:12"), isNull(), isNull(), eq(123L), anyString(),
                argThat(rows -> rows.get(0).get(0).text().equals("Мои мероприятия")
                        && rows.get(0).get(1).text().equals("Меню")));
    }

    @Test void stoppedConnectionsAndDisabledFeatureDoNotReceiveOrDownloadReceipts() {
        when(connections.byUser(123)).thenReturn(Optional.empty());
        handler.callback(choose(100));
        verifyNoInteractions(files,intake,delivery);
    }

    @Test void aDelegatedGuestConfirmationDoesNotOfferAnUnusableReceiptButton() {
        var guest = row(101,"Гостевая запись");
        guest.setPlayer(PlayerPadel.builder().id(99L).email("fixture@1padel.guest").activo(true).build());
        assertThat(buttons(guest,player.getId())).isEmpty();
        assertThat(buttons(row(100,"Собственная запись"),player.getId())).hasSize(1);
    }

    @Test void buttonsDoNotInitializeADetachedPlayerProfile() {
        var detached = mock(PlayerPadel.class);
        when(detached.getId()).thenReturn(42L);
        doThrow(new IllegalStateException("Профиль недоступен вне транзакции")).when(detached).isGuestAccount();
        var registration = row(100,"Собственная запись"); registration.setPlayer(detached);
        assertThat(buttons(registration,42)).hasSize(1);
        verify(detached,never()).isGuestAccount();
    }

    @Test void receiptPilotHidesButtonsOutsideItsScopeEvenWhenTheFeatureIsEnabled() {
        when(registrations.canUpload(any(), eq(42L))).thenReturn(false);
        assertThat(buttons(row(100, "Вне пилота чеков"), 42)).isEmpty();
    }
}
