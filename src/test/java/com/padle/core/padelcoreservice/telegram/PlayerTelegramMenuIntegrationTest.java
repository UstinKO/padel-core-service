package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramApi.Chat;
import com.padle.core.application.telegram.PlayerTelegramApi.Document;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import com.padle.core.application.telegram.PlayerTelegramApi.Result;
import com.padle.core.application.telegram.PlayerTelegramApi.Update;
import com.padle.core.application.telegram.PlayerTelegramApi.User;
import com.padle.core.application.receipts.ReceiptData.State;

import com.padle.core.application.telegram.TelegramPlayer;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.receipts.ReceiptData;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.*;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.receipts.*;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.padelcoreservice.service.TournamentParticipationService;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.padelcoreservice.service.TelegramParticipationCoordinator;
import com.padle.core.padelcoreservice.support.OwnerFixtures;
import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {"app.scheduling.enabled=false", "telegram.enabled=false",
        "telegram.players.enabled=true", "telegram.players.pilot-enabled=false",
        "telegram.players.menu.enabled=true", "telegram.players.menu.pilot-enabled=false",
        "telegram.players.automatic-enabled=false", "telegram.players.daily-summary-enabled=false",
        "telegram.players.bot-username=OnePadelFixtureBot", "app.base-url=https://padel.example"})
@Transactional
class PlayerTelegramMenuIntegrationTest {
    @MockitoBean PlayerTelegramApi api;
    @MockitoBean PlayerTelegramOrganizerContact contact;
    @MockitoBean PlayerTelegramFiles files;
    @MockitoBean ReceiptProperties receiptProperties;
    @MockitoBean EmailService email;
    @Autowired PlayerTelegramUpdateHandler poller;
    @Autowired PlayerTelegramLinks links;
    @Autowired PlayerTelegramStore connections;
    @Autowired PlayerRepository players;
    @Autowired TournamentRepository tournaments;
    @Autowired TournamentRegistrationRepository registrations;
    @Autowired ClubRepository clubs;
    @Autowired OwnerFixtures owners;
    @Autowired TelegramParticipationCoordinator coordinator;
    @Autowired ParticipationRequestStore requests;
    @Autowired ReceiptStore receiptStore;
    @Autowired PaymentRepository payments;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired TournamentParticipationService participation;
    @Autowired TournamentService tournamentService;
    private static final AtomicLong IDS = new AtomicLong(8_165_700_000L);
    private final List<SentTelegramMessage> sent = new ArrayList<>();
    private long userId;
    private long initialDeliveryId;

    @BeforeEach void setup() {
        userId = IDS.incrementAndGet();
        initialDeliveryId = userId;
        when(api.available()).thenReturn(true);
        when(api.send(anyLong(), anyString(), anyList())).thenAnswer(call -> {
            sent.add(new SentTelegramMessage(call.getArgument(0), call.getArgument(1), call.getArgument(2)));
            return new Result("SENT", IDS.incrementAndGet());
        });
        when(receiptProperties.enabled()).thenReturn(true);
        when(receiptProperties.pilotEnabled()).thenReturn(true);
        when(files.download("fixture-file")).thenReturn(new ReceiptData.File("application/pdf",
                "%PDF-1.7\nsynthetic test receipt".getBytes(StandardCharsets.US_ASCII)));
    }

    @AfterEach void cleanupDeliveryLedgerOnlyForThisTest() {
        var cleanup = new TransactionTemplate(transactions);
        cleanup.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        cleanup.executeWithoutResult(status -> jdbc.update(
                "DELETE FROM player_telegram_deliveries WHERE chat_id>=? AND chat_id<=?",
                initialDeliveryId, IDS.get()));
    }

    @Test void expiredCancellationExplainsNextStepAndContactCommandsDoNotChangeRegistration() {
        var row = row("ru");
        row.getTournament().setDeadlineCancelacion(LocalDateTime.now().minusMinutes(1));
        tournaments.saveAndFlush(row.getTournament());
        when(contact.url()).thenReturn(java.util.Optional.of("https://t.me/fixture_organizer"));
        connect(row.getPlayer());
        assertThat(buttons()).anyMatch(button -> "Связаться с организатором".equals(button.text()));
        click("m:events:0");
        click(buttonStarting("m:v:").callbackData());
        assertThat(last().text()).contains("Срок самостоятельной отмены истёк", "свяжись с организатором");
        assertThat(buttons()).noneMatch(button -> button.callbackData() != null
                && button.callbackData().startsWith("m:w:"));
        assertThat(buttons()).anyMatch(button -> "https://t.me/fixture_organizer".equals(button.url()));
        command("/contact");
        assertThat(last().text()).contains("личный Telegram");
        command("/help");
        assertThat(last().text()).contains("личный Telegram");
        assertThat(row.getIsActive()).isTrue();
        assertThat(row.getCancellationVersion()).isZero();
        assertThat(requests.findCurrent(row.getId())).isEmpty();
        assertThat(payments.findByRegistrationId(row.getId())).isEmpty();
    }

    @Test void playerCanOpenOwnEventsConfirmKeepThenWithdrawWithoutAutomaticRequests() {
        var row = row("ru");
        connect(row.getPlayer());
        assertThat(last().text()).contains(row.getPlayer().getNombreCompleto());
        assertThat(button("m:events:0").text()).isEqualTo("Мои мероприятия");
        assertThat(requests.findCurrent(row.getId())).isEmpty();
        click("m:events:0");
        String view = buttonStarting("m:v:").callbackData();
        click(view);
        assertThat(last().text()).contains("Fixture club", "UTC-03:00", "Подтверждение пока не запрошено");
        assertThat(buttons().stream().noneMatch(b -> b.callbackData() != null
                && b.callbackData().startsWith("m:c:"))).isTrue();
        assertThat(requests.findCurrent(row.getId())).isEmpty();
        coordinator.prepare(row.getTournament().getId());
        click(view);
        String confirm = buttonStarting("m:c:").callbackData();
        click(confirm);
        assertThat(requests.findCurrent(row.getId())).map(ParticipationRequestStore.Request::status)
                .contains(ParticipationStatus.CONFIRMED);
        int beforeRepeat = sent.size();
        click(confirm);
        assertThat(sent).hasSize(beforeRepeat);
        click(view);
        click(buttonStarting("m:w:").callbackData());
        String yes = buttonStarting("m:x:").callbackData();
        click(buttonStarting("m:v:").callbackData());
        assertThat(row.getIsActive()).isTrue();
        click(view);
        click(buttonStarting("m:w:").callbackData());
        click(buttonStarting("m:x:").callbackData());
        assertThat(row.isCancelled()).isTrue();
        assertThat(row.getCancellationVersion()).isEqualTo(1L);
        click(yes);
        assertThat(row.getCancellationVersion()).isEqualTo(1L);
        assertThat(payments.findByRegistrationId(row.getId())).isEmpty();
        assertThat(sent).allMatch(message -> message.chatId() == userId);
        verify(api, never()).updates(anyLong());
    }

    @Test void pairWithdrawalLeavesPartnerRegisteredAndFullPairCancellationIsClearlyOnWebsite() {
        var row = row("es");
        var partner = player("es");
        row.getTournament().setModalidad(Modalidad.DOBLES);
        row.setIsDoubleRegistration(true);
        row.setPartner(partner);
        row.setMainPlayerId(row.getPlayer().getId());
        var other = registrations.saveAndFlush(TournamentRegistration.builder().tournament(row.getTournament())
                .player(partner).partner(row.getPlayer()).mainPlayerId(row.getPlayer().getId())
                .isDoubleRegistration(true).status(RegistrationStatus.CONFIRMED).isActive(true).build());
        registrations.saveAndFlush(row);
        connect(row.getPlayer());
        click("m:events:0");
        click(buttonStarting("m:v:").callbackData());
        assertThat(buttons()).anySatisfy(button -> {
            assertThat(button.text()).isEqualTo("Cancelar la pareja en el sitio");
            assertThat(button.url()).isEqualTo("https://padel.example/players/dashboard");
        });
        click(buttonStarting("m:w:").callbackData());
        assertThat(last().text()).contains("Tu compañero seguirá inscripto");
        click(buttonStarting("m:x:").callbackData());
        assertThat(row.isCancelled()).isTrue();
        assertThat(other.getIsActive()).isTrue();
        assertThat(other.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(other.getPartner()).isNull();
    }

    @Test void reservePromotionDeclineAfterDeadlineRetainsPartnerAndRecordsOwnAnswer() {
        var row = pair("ru", RegistrationStatus.CONFIRMED);
        requests.open(row.getId(), null, ParticipationRequestStore.Trigger.RESERVE, OffsetDateTime.now());
        var request = requests.findCurrent(row.getId()).orElseThrow();
        assertThat(request.trigger()).isEqualTo(ParticipationRequestStore.Trigger.RESERVE);
        row.getTournament().setFechaInicio(LocalDate.now());
        row.getTournament().setHoraInicio(LocalTime.now().plusMinutes(30));
        tournaments.saveAndFlush(row.getTournament());
        connect(row.getPlayer());
        click("m:events:0");
        click(buttonStarting("m:v:").callbackData());
        assertThat(last().text()).contains("Напарник: Fixture Player");
        assertThat(buttons()).noneMatch(b -> b.callbackData() != null && b.callbackData().startsWith("m:w:"));
        String decline = buttonStarting("m:d:").callbackData();
        click(decline);
        assertThat(row.getIsActive()).isTrue();
        String yes = buttonStarting("m:n:").callbackData();
        click(buttonStarting("m:v:").callbackData());
        assertThat(row.getIsActive()).isTrue();
        click(decline);
        click(yes);
        assertThat(row.isCancelled()).isTrue();
        assertThat(requests.findById(request.id())).map(ParticipationRequestStore.Request::status)
                .contains(ParticipationStatus.DECLINED);
        var partner = registrations.findByTournamentIdAndPlayerId(row.getTournament().getId(), row.getPartner().getId()).orElseThrow();
        assertThat(partner.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(partner.needsReplacementInMain()).isTrue();
        assertThat(payments.findByRegistrationId(row.getId())).isEmpty();
    }

    @Test void incompletePairShowsReplacementAndCannotUseAnOldWithdrawalToRemoveTheLastPlayer() {
        var row = pair("ru", RegistrationStatus.CONFIRMED);
        connect(row.getPlayer());
        click("m:events:0");
        String view = buttonStarting("m:v:").callbackData();
        click(view);
        click(buttonStarting("m:w:").callbackData());
        String oldYes = buttonStarting("m:x:").callbackData();
        long partnerId = row.getPartner().getId();
        tournamentService.cancelRegistration(row.getTournament().getId(), partnerId, null);
        click(view);
        assertThat(last().text()).contains("Нужна замена", "место сохранено");
        assertThat(buttons()).anyMatch(b -> b.text().equals("Добавить напарника на сайте"));
        assertThat(buttons()).noneMatch(b -> b.callbackData() != null && b.callbackData().startsWith("m:w:"));
        click(oldYes);
        assertThat(row.getIsActive()).isTrue();
        assertThat(last().text()).contains("больше недоступна");
    }

    @Test void replacementLinksRespectBookerAndReserveExitExplainsQueueRetention() {
        var row = pair("en", RegistrationStatus.WAITLIST);
        row.setPairBookedBy(row.getPlayer().getId());
        connect(row.getPlayer());
        click("m:events:0");
        String view = buttonStarting("m:v:").callbackData();
        click(view);
        assertThat(buttons()).anyMatch(b -> b.text().equals("Replace partner on the website"));
        assertThat(buttons()).anyMatch(b -> b.text().equals("Find my replacement on the website"));
        row.setPairBookedBy(row.getPartner().getId());
        click(view);
        assertThat(buttons()).noneMatch(b -> b.text().equals("Replace partner on the website"));
        click(buttonStarting("m:w:").callbackData());
        assertThat(last().text()).contains("original queue time");
        click(buttonStarting("m:x:").callbackData());
        assertThat(row.isCancelled()).isTrue();
        var partner = registrations.findByTournamentIdAndPlayerId(row.getTournament().getId(), row.getPartner().getId()).orElseThrow();
        assertThat(partner.getIsActive()).isTrue();
        assertThat(partner.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        assertThat(partner.queueTime()).isEqualTo(row.queueTime());
    }

    @Test void lastParticipantWithAcceptedTermsMustReviewFullCancellationOnWebsite() {
        var row = pair("ru", RegistrationStatus.CONFIRMED);
        row.setPairTermsVersion(1);
        row.setPairTermsAcceptedAt(LocalDateTime.now());
        row.setPairTermsAcceptedBy(row.getPlayer().getId());
        row.setPairTermsPricePerPlayer(new BigDecimal("1000"));
        row.setPairTermsCurrency("ARS");
        row.setPairTermsFreeUntil(LocalDateTime.now().minusHours(1));
        row.setPairTermsLateFraction(new BigDecimal("0.5"));
        requests.open(row.getId(), null, ParticipationRequestStore.Trigger.RESERVE, OffsetDateTime.now());
        tournamentService.cancelRegistration(row.getTournament().getId(), row.getPartner().getId(), null);
        connect(row.getPlayer());
        click("m:events:0");
        String view = buttonStarting("m:v:").callbackData();
        click(view);
        assertThat(buttons()).anyMatch(b -> b.text().equals("Не смогу сыграть — на сайте")
                && b.url().equals("https://padel.example/players/dashboard"));
        assertThat(buttons()).noneMatch(b -> b.callbackData() != null
                && (b.callbackData().startsWith("m:d:") || b.callbackData().startsWith("m:w:")));
        click(view.replace("m:v:", "m:n:"));
        assertThat(row.getIsActive()).isTrue();
        assertThat(payments.findByRegistrationId(row.getId())).isEmpty();
    }

    @Test void changedStartCannotDeclineFromTelegram() {
        var row = pair("ru", RegistrationStatus.CONFIRMED);
        coordinator.prepare(row.getTournament().getId());
        var request = requests.findCurrent(row.getId()).orElseThrow();
        long start = row.getTournament().getFechaInicio().atTime(row.getTournament().getHoraInicio())
                .atOffset(ZoneOffset.ofHours(-3)).toEpochSecond();
        assertThatThrownBy(() -> participation.declineTelegram(request.id(), row.getPlayer().getId(), start + 1))
                .isInstanceOf(AccountException.class);
        assertThat(row.getIsActive()).isTrue();
        assertThat(requests.findById(request.id())).map(ParticipationRequestStore.Request::status)
                .contains(ParticipationStatus.PENDING);
    }

    @Test void delegatedAndOutdatedRequestsCannotBeReportedAsOwnDecline() {
        var row = pair("ru", RegistrationStatus.CONFIRMED);
        var other = registrations.findByTournamentIdAndPlayerId(row.getTournament().getId(), row.getPartner().getId()).orElseThrow();
        other.getPlayer().setEmail(UUID.randomUUID() + "@1padel.guest");
        var delegated = requests.open(other.getId(), row.getPlayer().getId(), ParticipationRequestStore.Trigger.RESERVE,
                OffsetDateTime.now()).orElseThrow();
        long start = row.getTournament().getFechaInicio().atTime(row.getTournament().getHoraInicio())
                .atOffset(ZoneOffset.ofHours(-3)).toEpochSecond();
        assertThatThrownBy(() -> participation.declineTelegram(delegated, row.getPlayer().getId(), start))
                .isInstanceOf(AccountException.class);
        assertThat(other.getIsActive()).isTrue();
        var own = requests.open(row.getId(), null, ParticipationRequestStore.Trigger.RESERVE,
                OffsetDateTime.now()).orElseThrow();
        row.setCancellationVersion(row.getCancellationVersion() + 1);
        assertThatThrownBy(() -> participation.declineTelegram(own, row.getPlayer().getId(), start))
                .isInstanceOf(AccountException.class);
        assertThat(row.getIsActive()).isTrue();
        assertThat(requests.findById(own)).map(ParticipationRequestStore.Request::status)
                .contains(ParticipationStatus.PENDING);
    }

    private TournamentRegistration pair(String language, RegistrationStatus status) {
        var row = row(language);
        var partner = player(language);
        var event = row.getTournament();
        event.setTipo(TournamentType.AMERICANO_TEAMS);
        event.setModalidad(Modalidad.DOBLES);
        row.setIsDoubleRegistration(true);
        row.setPartner(partner);
        row.setMainPlayerId(row.getPlayer().getId());
        row.setPairBookingId(UUID.randomUUID());
        row.setPairBookedBy(row.getPlayer().getId());
        row.setStatus(status);
        row.setQueuedAt(LocalDateTime.now().minusDays(2));
        registrations.saveAndFlush(TournamentRegistration.builder().tournament(event)
                .player(partner).partner(row.getPlayer()).mainPlayerId(row.getPlayer().getId())
                .pairBookingId(row.getPairBookingId()).pairBookedBy(row.getPlayer().getId())
                .queuedAt(row.queueTime()).isDoubleRegistration(true).status(status).isActive(true).build());
        return registrations.saveAndFlush(row);
    }

    @Test void startedEventRemainsInMenuForReceiptWithoutReopeningParticipationActions() {
        var row = row("ru");
        var start = ZonedDateTime.now(ZoneId.of("America/Argentina/Buenos_Aires")).minusHours(1);
        row.getTournament().setFechaInicio(start.toLocalDate());
        row.getTournament().setHoraInicio(start.toLocalTime());
        row.getTournament().setDurationMinutes(120);
        tournaments.saveAndFlush(row.getTournament());
        when(receiptProperties.pilotEnabled()).thenReturn(false);
        connect(row.getPlayer());
        click("m:events:0");
        var view = buttonStarting("m:v:").callbackData();
        click(view);
        assertThat(last().text()).contains("двух часов после");
        assertThat(buttons()).anyMatch(button -> button.callbackData() != null && button.callbackData().startsWith("r:"));
        assertThat(buttons()).noneMatch(button -> button.callbackData() != null
                && (button.callbackData().startsWith("m:c:") || button.callbackData().startsWith("m:w:")
                || button.callbackData().startsWith("m:d:")));
        assertThat(requests.findCurrent(row.getId())).isEmpty();
        poller.handle(new Update(IDS.incrementAndGet(), new Message(IDS.incrementAndGet(), new User(userId),
                new Chat(userId, "private"), null, List.of(), new Document("fixture-file", "application/pdf", 50L)), null));
        click(buttonStarting("q:").callbackData());
        assertThat(receiptStore.list(row.getTournament().getId())).singleElement()
                .satisfies(receipt -> assertThat(receipt.state()).isEqualTo(State.PENDING));
        assertThat(payments.findByRegistrationId(row.getId())).isEmpty();
        row.getTournament().setFechaInicio(start.minusDays(1).toLocalDate());
        tournaments.saveAndFlush(row.getTournament());
        click(view);
        assertThat(last().text()).contains("больше недоступна");
        assertThat(row.getIsActive()).isTrue();
    }

    @Test void startedPairDoesNotOfferPartnerReplacementOrCancellation() {
        var row = pair("en", RegistrationStatus.CONFIRMED);
        var start = ZonedDateTime.now(ZoneId.of("America/Argentina/Buenos_Aires")).minusMinutes(30);
        row.getTournament().setFechaInicio(start.toLocalDate());
        row.getTournament().setHoraInicio(start.toLocalTime());
        row.getTournament().setDurationMinutes(90);
        tournaments.saveAndFlush(row.getTournament());
        when(receiptProperties.pilotEnabled()).thenReturn(false);
        connect(row.getPlayer());
        click("m:events:0");
        click(buttonStarting("m:v:").callbackData());
        assertThat(buttons()).noneMatch(button -> button.text().contains("partner on")
                || button.text().contains("Cancel") || button.text().contains("replacement"));
        assertThat(buttons()).anyMatch(button -> button.callbackData() != null && button.callbackData().startsWith("r:"));
        row.getTournament().setFechaInicio(start.plusDays(1).toLocalDate());
        row.getTournament().setEstado(TournamentStatus.FINALIZADO);
        tournaments.saveAndFlush(row.getTournament());
        click("m:events:0");
        click(buttonStarting("m:v:").callbackData());
        assertThat(buttons()).noneMatch(button -> button.text().contains("partner on")
                || button.text().contains("Cancel") || button.text().contains("replacement"));
        assertThat(buttons()).anyMatch(button -> button.callbackData() != null && button.callbackData().startsWith("r:"));
    }

    @Test void aReceiptRequiresExplicitEventSelectionAndNeverCreatesAPayment() {
        var row = row("en");
        when(receiptProperties.pilotPlayerId()).thenReturn(row.getPlayer().getId());
        when(receiptProperties.pilotTournamentId()).thenReturn(row.getTournament().getId());
        connect(row.getPlayer());
        click("m:receipts");
        assertThat(last().text()).contains("PDF");
        poller.handle(new Update(IDS.incrementAndGet(), new Message(IDS.incrementAndGet(), new User(userId),
                new Chat(userId, "private"), null, List.of(), new Document("fixture-file", "application/pdf", 50L)), null));
        assertThat(receiptStore.list(row.getTournament().getId())).isEmpty();
        String choice = buttonStarting("q:").callbackData();
        click(choice);
        assertThat(receiptStore.list(row.getTournament().getId())).singleElement()
                .satisfies(receipt -> assertThat(receipt.state()).isEqualTo(ReceiptData.State.PENDING));
        assertThat(payments.findByRegistrationId(row.getId())).isEmpty();
        assertThat(button("m:events:0").text()).isEqualTo("My events");
        assertThat(button("m:home").text()).isEqualTo("Menu");
        click("m:events:0");
        assertThat(buttons()).anyMatch(b -> b.callbackData() != null && b.callbackData().startsWith("m:v:"));
        assertThat(receiptStore.list(row.getTournament().getId())).hasSize(1);
        click(choice);
        assertThat(receiptStore.list(row.getTournament().getId())).hasSize(1);
        verify(files, times(1)).download("fixture-file");
    }

    @Test void foreignUserMovedEventAndRenewedConnectionCannotUseOldButtons() {
        var row = row("ru");
        connect(row.getPlayer());
        click("m:events:0");
        String view = buttonStarting("m:v:").callbackData();
        click(view);
        String withdraw = buttonStarting("m:w:").callbackData();
        long realUser = userId;
        userId = IDS.incrementAndGet();
        var stranger = player("ru");
        connect(stranger);
        click(withdraw);
        assertThat(row.getIsActive()).isTrue();
        assertThat(last().text()).contains("больше недоступна");
        userId = realUser;
        row.getTournament().setHoraInicio(LocalTime.of(13, 0));
        click(withdraw);
        assertThat(last().text()).contains("больше недоступна");
        row.getTournament().setHoraInicio(LocalTime.NOON);
        jdbc.update("UPDATE player_telegram_connections SET linked_at=linked_at+INTERVAL '1 second' WHERE player_id=?",
                row.getPlayer().getId());
        click(withdraw);
        assertThat(last().text()).contains("больше недоступна");
        assertThat(row.getIsActive()).isTrue();
        command("/stop");
        assertThat(connections.byUser(userId)).isEmpty();
        click(withdraw);
        assertThat(last().text()).contains("Primero conectá");
    }

    @Test void groupMessagesAndCallbacksAreIgnored() {
        var row = row("ru");
        connect(row.getPlayer());
        int before = sent.size();
        poller.handle(new Update(IDS.incrementAndGet(), new Message(1, new User(userId),
                new Chat(-100, "supergroup"), "/events"), null));
        poller.handle(new Update(IDS.incrementAndGet(), null, new Callback("group", new User(userId),
                new Message(1, new User(userId), new Chat(-100, "group"), "fixture"), "m:events:0")));
        assertThat(sent).hasSize(before);
    }

    private void connect(PlayerPadel player) {
        var profile = new TelegramPlayer(player.getId(), player.getNombreCompleto(),
                player.isActivo(), player.isGuestAccount(), player.getLocale());
        String url = links.issue(profile, player.getLocale()).url();
        command("/start " + url.substring(url.indexOf("start=") + 6));
        command("/start");
    }

    private void command(String command) {
        poller.handle(new Update(IDS.incrementAndGet(), new Message(IDS.incrementAndGet(),
                new User(userId), new Chat(userId, "private"), command), null));
    }

    private void click(String data) {
        poller.handle(new Update(IDS.incrementAndGet(), null, new Callback("fixture-" + IDS.incrementAndGet(),
                new User(userId), new Message(IDS.incrementAndGet(), new User(999),
                new Chat(userId, "private"), "fixture"), data)));
    }

    private SentTelegramMessage last() { return sent.get(sent.size() - 1); }
    private List<Button> buttons() { return last().buttons().stream().flatMap(List::stream).toList(); }
    private Button button(String data) {
        return buttons().stream().filter(b -> data.equals(b.callbackData())).findFirst().orElseThrow();
    }
    private Button buttonStarting(String prefix) {
        return buttons().stream().filter(b -> b.callbackData() != null && b.callbackData().startsWith(prefix))
                .findFirst().orElseThrow();
    }

    private PlayerPadel player(String language) {
        return players.saveAndFlush(PlayerPadel.builder().nombre("Fixture").apellido("Player")
                .email(UUID.randomUUID() + "@example.test").passwordHash("fixture-hash")
                .activo(true).emailConfirmado(true).nivelJugador(Nivel.C7).preferredLocale(language).build());
    }

    private TournamentRegistration row(String language) {
        var owner = owners.saveAndFlush(Owner.builder().email(UUID.randomUUID() + "@example.test")
                .password("fixture").firstName("Fixture").lastName("Owner").role(OwnerRole.ORGANIZER).isActive(true).build());
        var club = clubs.saveAndFlush(Club.builder().nombre("Fixture club " + UUID.randomUUID()).isActive(true).build());
        var event = tournaments.saveAndFlush(Tournament.builder().nombre("Fixture event").ownerId(owner.getId())
                .clubId(club.getId()).fechaInicio(LocalDate.now().plusDays(5)).horaInicio(LocalTime.NOON)
                .tipo(TournamentType.CANCHA_ABIERTA).modalidad(Modalidad.INDIVIDUAL).generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.TODOS).cupoMax(8).precio(new BigDecimal("1000")).moneda("ARS")
                .estado(TournamentStatus.REGISTRO_ABIERTO).contactoOrganizador("fixture@example.test").build());
        return registrations.saveAndFlush(TournamentRegistration.builder().tournament(event).player(player(language))
                .status(RegistrationStatus.CONFIRMED).isActive(true).position(1).build());
    }
}
