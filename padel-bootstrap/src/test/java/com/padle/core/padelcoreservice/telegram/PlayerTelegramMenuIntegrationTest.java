package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.receipts.ReceiptData;
import com.padle.core.application.receipts.ReceiptData.State;
import com.padle.core.application.receipts.ReceiptStore;
import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.CanchaBookingStore;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramApi.Chat;
import com.padle.core.application.telegram.PlayerTelegramApi.Document;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import com.padle.core.application.telegram.PlayerTelegramApi.Result;
import com.padle.core.application.telegram.PlayerTelegramApi.Update;
import com.padle.core.application.telegram.PlayerTelegramApi.User;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Reason;
import com.padle.core.application.telegram.PlayerTelegramBookingStatistics;
import com.padle.core.application.telegram.PlayerTelegramBotActions;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramLinks;
import com.padle.core.application.telegram.PlayerTelegramOrganizerContact;
import com.padle.core.application.telegram.TelegramPlayer;
import com.padle.core.application.telegram.TelegramNotifications;
import com.padle.core.application.tournament.*;
import com.padle.core.integrations.telegram.PlayerTelegramFiles;
import com.padle.core.padelcoreservice.config.PlayerTelegramBookingProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramEarlyPriceProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramEventPaymentProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramPaymentProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramTariffProperties;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.receipts.*;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.padelcoreservice.service.TelegramParticipationCoordinator;
import com.padle.core.padelcoreservice.service.TournamentParticipationService;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.padelcoreservice.support.OwnerFixtures;
import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.*;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {"app.scheduling.enabled=false", "telegram.enabled=false",
        "telegram.players.enabled=true", "telegram.players.pilot-enabled=false",
        "telegram.players.menu.enabled=true", "telegram.players.menu.pilot-enabled=false",
        "telegram.players.automatic-enabled=false", "telegram.players.daily-summary-enabled=false",
        "telegram.players.bot-username=OnePadelFixtureBot", "telegram.players.bot-token=fixture-booking-key",
        "app.base-url=https://padel.example"})
@Transactional
class PlayerTelegramMenuIntegrationTest {
    @MockitoBean PlayerTelegramApi api;
    @MockitoBean PlayerTelegramOrganizerContact contact;
    @MockitoBean PlayerTelegramFiles files;
    @MockitoBean ReceiptProperties receiptProperties;
    @MockitoBean EmailService email;
    @MockitoBean PlayerTelegramBookingProperties bookingProperties;
    @Autowired PlayerTelegramProperties telegramProperties;
    @Autowired PlayerTelegramBookingService bookingService;
    @Autowired CanchaBookingStore prices;
    @MockitoBean PlayerTelegramTariffProperties tariffProperties;
    @MockitoBean PlayerTelegramEarlyPriceProperties earlyPrice;
    @MockitoBean PlayerTelegramPaymentProperties paymentProperties;
    @MockitoBean PlayerTelegramEventPaymentProperties eventPaymentProperties;
    @Autowired PlayerTelegramBookingStatistics bookingStatistics;
    @MockitoSpyBean PlayerTelegramBookingJourney bookingJourney;
    @Autowired EntityManager entityManager;
    @Autowired PlayerTelegramBotActions poller;
    @Autowired PlayerTelegramLinks links;
    @Autowired PlayerTelegramConnections connections;
    @Autowired PlayerRepository players;
    @Autowired TournamentRepository tournaments;
    @Autowired TournamentRegistrationRepository registrations;
    @Autowired ClubRepository clubs;
    @Autowired OwnerFixtures owners;
    @Autowired TelegramParticipationCoordinator coordinator;
    @Autowired TelegramNotifications notifications;
    @Autowired ParticipationRequestStore requests;
    @Autowired ReceiptStore receiptStore;
    @Autowired PaymentRepository payments;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired TournamentParticipationService participation;
    @Autowired TournamentService tournamentService;
    private static final AtomicLong IDS = new AtomicLong(8_165_700_000L);
    private final List<SentTelegramMessage> sent = new ArrayList<>();
    private final Set<Long> observedPlayers = new HashSet<>();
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
        when(api.send(anyLong(), anyString(), anyList(), anyList())).thenAnswer(call -> {
            sent.add(new SentTelegramMessage(call.getArgument(0), call.getArgument(1), call.getArgument(2), call.getArgument(3)));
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
        cleanup.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM player_telegram_deliveries WHERE chat_id>=? AND chat_id<=?",
                    initialDeliveryId, IDS.get());
            observedPlayers.forEach(playerId -> jdbc.update(
                    "DELETE FROM player_telegram_booking_steps WHERE player_id=?", playerId));
        });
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

    @ParameterizedTest
    @CsvSource({
            "PADEL_CLINIC, false", "PADEL_CLINIC, true", "CANCHA_ABIERTA, false",
            "KING_OF_COURT, true", "AMERICANO, false"
    })
    void manualRequestCancelsOnlyAfterConfirmationAndAppearsInOrganizerHistory(TournamentType type, boolean confirmFirst) {
        var row = row("ru");
        row.getTournament().setTipo(type);
        tournaments.saveAndFlush(row.getTournament());
        long eventId = row.getTournament().getId();
        connect(row.getPlayer());
        coordinator.prepare(eventId);
        var request = requests.findCurrent(row.getId()).orElseThrow();
        long start = row.getTournament().getFechaHoraInicioCompleta()
                .atZone(ZoneId.of(row.getTournament().getTimeZone())).toEpochSecond();
        if (confirmFirst) {
            participation.confirmTelegram(request.id(), row.getPlayer().getId(), start);
        }
        String decline = declineButton(row);
        click(decline);
        assertThat(last().text()).contains("Fixture event", "Fixture club", "UTC-03:00");
        assertThat(row.getIsActive()).isTrue();
        assertThat(requests.organizerDeclines(eventId)).isEmpty();
        click(buttonStarting("m:k:").callbackData());
        verify(api).editKeyboard(eq(userId), anyLong(), eq(List.of()));
        assertThat(row.getIsActive()).isTrue();
        click(decline);
        String cancel = buttonStarting("m:y:").callbackData();
        click(cancel);
        assertThat(last().text()).contains("Fixture event", "отменена");
        click(cancel);
        assertThat(row.isCancelled()).isTrue();
        assertThat(row.getCancellationVersion()).isEqualTo(1L);

        var owner = Owner.builder().id(row.getTournament().getOwnerId()).role(OwnerRole.ORGANIZER).build();
        var summary = coordinator.summary(eventId, owner);
        assertThat(summary.participants()).isEmpty();
        assertThat(summary.timeZone()).isEqualTo("America/Argentina/Buenos_Aires");
        assertThat(summary.declines()).singleElement().satisfies(reply -> {
            assertThat(reply.name()).isEqualTo(row.getPlayer().getNombreCompleto());
            assertThat(reply.respondedAt()).isNotNull();
        });
        assertThat(payments.findByRegistrationId(row.getId())).isEmpty();
    }

    @Test void clinicCancellationDeadlineIsRecheckedAfterThePrompt() {
        var row = clinicRow();
        long eventId = row.getTournament().getId();
        when(contact.url()).thenReturn(java.util.Optional.of("https://t.me/fixture_organizer"));
        connect(row.getPlayer());
        coordinator.prepare(eventId);
        String decline = declineButton(row);
        click(decline);
        String cancel = buttonStarting("m:y:").callbackData();
        row.getTournament().setDeadlineCancelacion(LocalDateTime.now().minusMinutes(1));
        tournaments.saveAndFlush(row.getTournament());

        click(cancel);
        assertThat(last().text()).contains("Срок самостоятельной отмены истёк");
        assertThat(buttons()).anyMatch(button -> "https://t.me/fixture_organizer".equals(button.url()));
        click(decline);
        assertThat(last().text()).contains("Срок самостоятельной отмены истёк");
        assertThat(buttons()).noneMatch(button -> cancel.equals(button.callbackData()));
        assertThat(row.getIsActive()).isTrue();
        assertThat(requests.organizerDeclines(eventId)).isEmpty();
    }

    private String declineButton(TournamentRegistration row) {
        var request = requests.findCurrent(row.getId()).orElseThrow();
        long start = row.getTournament().getFechaHoraInicioCompleta()
                .atZone(ZoneId.of(row.getTournament().getTimeZone())).toEpochSecond();
        var player = row.getPlayer();
        return notifications.declineButton(request.id(), player.getId(), userId, start, player.getLocale())
                .orElseThrow().callbackData();
    }

    private TournamentRegistration clinicRow() {
        var row = row("ru");
        row.getTournament().setTipo(TournamentType.PADEL_CLINIC);
        tournaments.saveAndFlush(row.getTournament());
        return row;
    }

    @Test void playerCanOpenOwnEventsConfirmKeepThenWithdrawWithoutAutomaticRequests() {
        var row = row("ru");
        when(receiptProperties.pilotPlayerId()).thenReturn(row.getPlayer().getId());
        when(receiptProperties.pilotTournamentId()).thenReturn(row.getTournament().getId());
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
        assertThat(last().text()).contains("Участие в");
        assertThat(buttonStarting("r:").text()).isEqualTo("Отправить чек");
        assertThat(buttonStarting("cash:").text()).isEqualTo("Оплачу наличными");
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
        var start = ZonedDateTime.now(ZoneId.of(row.getTournament().getTimeZone())).plusMinutes(30);
        row.getTournament().setFechaInicio(start.toLocalDate());
        row.getTournament().setHoraInicio(start.toLocalTime());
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

    @ParameterizedTest
    @CsvSource({"AMERICANO, false", "AMERICANO_TEAMS, true"})
    void manualPairRequestCancelsOnlyThePlayerAndListsTheirDecline(TournamentType type, boolean confirmFirst) {
        var row = pair("ru", RegistrationStatus.CONFIRMED);
        var event = row.getTournament();
        event.setTipo(type);
        tournaments.saveAndFlush(event);
        long partnerId = row.getPartner().getId();
        connect(row.getPlayer());
        coordinator.prepare(event.getId());
        var request = requests.findCurrent(row.getId()).orElseThrow();
        if (confirmFirst) {
            long start = event.getFechaHoraInicioCompleta().atZone(ZoneId.of(event.getTimeZone())).toEpochSecond();
            participation.confirmTelegram(request.id(), row.getPlayer().getId(), start);
        }

        click(declineButton(row));
        assertThat(last().text()).containsIgnoringCase("напарник").contains("на сайте", "Fixture club");
        assertThat(row.getIsActive()).isTrue();
        click(buttonStarting("m:y:").callbackData());
        assertThat(row.isCancelled()).isTrue();
        var partner = registrations.findByTournamentIdAndPlayerId(event.getId(), partnerId).orElseThrow();
        assertThat(partner.getIsActive()).isTrue();
        assertThat(partner.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(partner.needsReplacementInMain()).isTrue();

        var owner = Owner.builder().id(event.getOwnerId()).role(OwnerRole.ORGANIZER).build();
        assertThat(coordinator.summary(event.getId(), owner).declines()).singleElement()
                .satisfies(reply -> assertThat(reply.name()).isEqualTo(row.getPlayer().getNombreCompleto()));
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

    @Test void selectedPairReceivesOneReceiptWithoutASecondChoice() {
        var row = pair("ru", RegistrationStatus.CONFIRMED);
        long event = row.getTournament().getId();
        when(receiptProperties.pilotEnabled()).thenReturn(false);
        connect(row.getPlayer());
        coordinator.prepare(event);
        click("m:events:0");
        click(buttonStarting("m:v:").callbackData());
        click(buttonStarting("m:c:").callbackData());
        assertThat(buttonStarting("cash:").text()).isEqualTo("Оплачу наличными");
        click(buttonStarting("r:").callbackData());
        assertThat(last().text()).contains("Я прикреплю", row.getTournament().getNombre());

        var file = new Document("fixture-file", "application/pdf", 50L);
        var update = new Update(IDS.incrementAndGet(), new Message(IDS.incrementAndGet(), new User(userId),
                new Chat(userId, "private"), null, List.of(), file), null);
        poller.handle(update);
        assertThat(last().text()).contains("передан организатору на проверку");
        assertThat(buttons()).noneMatch(b -> b.callbackData() != null && b.callbackData().startsWith("q:"));
        assertThat(receiptStore.list(event)).singleElement().satisfies(receipt -> {
            assertThat(receipt.registrationId()).isEqualTo(row.getId());
            assertThat(receipt.state()).isEqualTo(State.PENDING);
        });
        assertThat(payments.findByRegistrationId(row.getId())).isEmpty();

        poller.handle(update);
        poller.handle(new Update(IDS.incrementAndGet(), new Message(IDS.incrementAndGet(), new User(userId),
                new Chat(userId, "private"), null, List.of(), file), null));
        assertThat(buttonStarting("q:").text()).contains(row.getTournament().getNombre());
        assertThat(receiptStore.list(event)).hasSize(1);
        verify(files, times(1)).download("fixture-file");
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

    @ParameterizedTest
    @EnumSource(value = TournamentType.class, names = {"CANCHA_ABIERTA", "PADEL_CLINIC", "KING_OF_COURT", "AMERICANO"})
    void botBookingUsesTheRealRegistrationAndOldButtonCannotRebookAfterCancellation(TournamentType type) {
        var event = row("ru").getTournament();
        event.setTipo(type);
        tournaments.saveAndFlush(event);
        var player = bookingPlayer("ru");
        connect(player);
        assertThat(button("b:home").text()).isEqualTo("Записаться на мероприятие");
        assertThat(bookingStatistics.statistics(Instant.now()).allTime().registrations()).isZero();
        click("b:home");
        assertThat(buttons()).extracting(Button::text).contains("Канча-абьерта", "Тренировка + игры", "Турниры");
        String category = type == TournamentType.CANCHA_ABIERTA ? "CANCHA"
                : type == TournamentType.PADEL_CLINIC ? "TRAINING" : "INDIVIDUAL";
        click("b:l:" + category + ":0");
        click("b:v:" + Long.toString(event.getId(), 36));
        String register = buttonStarting("b:r:").callbackData();
        assertThat(register.getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(64);
        click(register);
        assertThat(last().text()).contains("Ты записан в основной состав");
        var saved = registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(bookingStatistics.statistics(Instant.now()).allTime())
                .isEqualTo(new PlayerTelegramBookingStatistics.Counts(1, 1, 1, 0));
        var journey = bookingJourney.journey(Instant.now()).allTime();
        assertThat(List.of(journey.catalogPlayers(), journey.selectedPlayers(), journey.attemptPlayers(), journey.bookedPlayers()))
                .containsExactly(1L, 1L, 1L, 1L);
        click(register);
        assertThat(last().text()).contains("уже записан");
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId()).orElseThrow().getId())
                .isEqualTo(saved.getId());
        click("m:events:0");
        assertThat(buttons()).anyMatch(button -> button.callbackData() != null
                && button.callbackData().startsWith("m:v:" + Long.toString(saved.getId(), 36) + ":"));
        tournamentService.cancelRegistration(event.getId(), player.getId(), "fixture cancellation");
        click(register);
        assertThat(last().text()).contains("Новая запись пока не создана");
        assertThat(saved.getIsActive()).isFalse();
        assertThat(telegramProperties.automaticEnabled()).isFalse();
        assertThat(telegramProperties.dailySummaryEnabled()).isFalse();
        assertThat(payments.findByRegistrationId(saved.getId())).isEmpty();
        assertThat(bookingStatistics.statistics(Instant.now()).allTime().registrations()).isEqualTo(1);
        click("b:v:" + Long.toString(event.getId(), 36));
        click(buttonStarting("b:r:").callbackData());
        assertThat(bookingStatistics.statistics(Instant.now()).allTime())
                .isEqualTo(new PlayerTelegramBookingStatistics.Counts(2, 1, 2, 0));
        assertThat(bookingJourney.journey(Instant.now()).allTime().bookedPlayers()).isEqualTo(1);
        assertThat(observedOutcome(player.getId(), Reason.ALREADY_REGISTERED)).isGreaterThan(0);
        assertThat(observedOutcome(player.getId(), Reason.CARD_CHANGED)).isGreaterThan(0);
    }

    @Test void changedPriceAndLastPlaceRequireNewReviewBeforeJoiningReserve() {
        var event = row("ru").getTournament();
        event.setCupoMax(2);
        tournaments.saveAndFlush(event);
        var player = bookingPlayer("ru");
        connect(player);
        String view = "b:v:" + Long.toString(event.getId(), 36);
        click(view);
        String old = buttonStarting("b:r:").callbackData();
        event.setPrecio(new BigDecimal("2000"));
        tournaments.saveAndFlush(event);
        click(old);
        assertThat(last().text()).contains("Новая запись пока не создана", "2000 ARS");
        assertThat(bookingStatistics.statistics(Instant.now()).allTime().registrations()).isZero();
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId())).isEmpty();
        String current = buttonStarting("b:r:").callbackData();
        var other = player("ru");
        other.setTelefono("+5491155551235");
        players.saveAndFlush(other);
        tournamentService.registerPlayer(event.getId(), other.getId());
        assertThat(bookingStatistics.statistics(Instant.now()).allTime().registrations()).isZero();
        click(current);
        assertThat(last().text()).contains("Новая запись пока не создана", "в резерв");
        assertThat(buttonStarting("b:r:").text()).isEqualTo("Встать в резерв");
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId())).isEmpty();
        click(buttonStarting("b:r:").callbackData());
        var saved = registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        assertThat(last().text()).contains("резерв · позиция 1");
        assertThat(bookingStatistics.statistics(Instant.now()).allTime())
                .isEqualTo(new PlayerTelegramBookingStatistics.Counts(1, 1, 0, 1));
        assertThat(bookingJourney.journey(Instant.now()).allTime().bookedPlayers()).isEqualTo(1);
        assertThat(observedOutcome(player.getId(), Reason.CARD_CHANGED)).isEqualTo(2);
    }

    @Test void pairsOnlyOpenTheirOwnWebsiteAndNeverOfferBookingCallbacks() {
        var event = row("en").getTournament();
        event.setModalidad(Modalidad.DOBLES);
        event.setTipo(TournamentType.AMERICANO_TEAMS);
        tournaments.saveAndFlush(event);
        var player = bookingPlayer("en");
        connect(player);
        click("b:tournaments");
        assertThat(buttons()).extracting(Button::text).contains("Individual", "Doubles");
        click("b:l:PAIRS:0");
        click("b:v:" + Long.toString(event.getId(), 36));
        assertThat(buttons()).anySatisfy(button -> {
            assertThat(button.text()).isEqualTo("Register on the website");
            assertThat(button.url()).isEqualTo("https://padel.example/torneo/" + event.getId());
        });
        assertThat(buttons()).noneMatch(button -> button.callbackData() != null
                && button.callbackData().startsWith("b:r:"));
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId())).isEmpty();
        assertThat(bookingStatistics.statistics(Instant.now()).allTime().registrations()).isZero();
        assertThat(observedOutcome(player.getId(), Reason.PAIRS_ON_SITE)).isEqualTo(1);
        assertThat(bookingJourney.journey(Instant.now()).allTime().attemptPlayers()).isZero();
    }

    @Test void bookingPilotRevocationForgedQuoteAndStartedEventCannotCreateRegistration() {
        var event = row("ru").getTournament();
        var player = bookingPlayer("ru");
        connect(player);
        String view = "b:v:" + Long.toString(event.getId(), 36);
        click(view);
        String register = buttonStarting("b:r:").callbackData();
        click(register.substring(0, register.lastIndexOf(':') + 1) + "forged");
        assertThat(last().text()).contains("Новая запись пока не создана");
        jdbc.update("UPDATE player_telegram_connections SET linked_at=linked_at+INTERVAL '1 second' WHERE player_id=?", player.getId());
        click(register);
        assertThat(last().text()).contains("Новая запись пока не создана");
        click(view);
        String renewed = buttonStarting("b:r:").callbackData();
        when(bookingProperties.allows(player.getId())).thenReturn(false);
        click(renewed);
        assertThat(last().text()).contains("Сейчас записаться");
        when(bookingProperties.allows(player.getId())).thenReturn(true);
        var started = ZonedDateTime.now(ZoneId.of("America/Argentina/Buenos_Aires")).minusMinutes(1);
        event.setFechaInicio(started.toLocalDate());
        event.setHoraInicio(started.toLocalTime());
        tournaments.saveAndFlush(event);
        click(renewed);
        assertThat(last().text()).contains("Сейчас записаться");
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId())).isEmpty();
        assertThat(bookingStatistics.statistics(Instant.now()).allTime().registrations()).isZero();
        assertThat(observedOutcome(player.getId(), Reason.EVENT_STARTED)).isEqualTo(1);
    }

    @Test void bookingFactRollsBackWithTheActualRegistration() {
        var event = row("ru").getTournament();
        var player = bookingPlayer("ru");
        connect(player);
        var parts = bookingService.review(userId, event.getId()).actionData().split(":");
        entityManager.flush();
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            var savepoint = connection.setSavepoint();
            bookingService.register(userId, event.getId(), Long.parseLong(parts[3], 36), parts[4]);
            entityManager.flush();
            assertThat(bookingStatistics.statistics(Instant.now()).allTime().registrations()).isEqualTo(1);
            connection.rollback(savepoint);
            entityManager.clear();
            return null;
        });
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId())).isEmpty();
        assertThat(bookingStatistics.statistics(Instant.now()).allTime().registrations()).isZero();
        assertThat(bookingJourney.journey(Instant.now()).allTime().bookedPlayers()).isZero();
    }

    @Test void journeyDeduplicatesCallbacksAndIgnoresGroupsUnlinkedAndMalformedActions() {
        var player = bookingPlayer("ru");
        connect(player);
        var callback = new Callback("same-journey-" + IDS.incrementAndGet(), new User(userId),
                new Message(1, new User(999), new Chat(userId, "private"), "fixture"), "b:home");
        poller.handle(new Update(IDS.incrementAndGet(), null, callback));
        poller.handle(new Update(IDS.incrementAndGet(), null, callback));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM player_telegram_booking_steps WHERE player_id=? AND step='CATALOG'",
                Long.class, player.getId())).isEqualTo(1);
        poller.handle(new Update(IDS.incrementAndGet(), null, new Callback("group-journey", new User(userId),
                new Message(1, new User(999), new Chat(-100, "group"), "fixture"), "b:home")));
        click("b:v:broken!");
        command("/stop");
        click("b:home");
        var counts = bookingJourney.journey(Instant.now()).allTime();
        assertThat(List.of(counts.catalogPlayers(), counts.selectedPlayers(), counts.attemptPlayers(), counts.bookedPlayers()))
                .containsExactly(1L, 0L, 0L, 0L);
        assertThat(counts.outcomes()).allMatch(row -> row.players() == 0);
    }

    @Test void journeyObservesRealContactAndLevelObstaclesWithoutPretendingThePlayerAttemptedBooking() {
        var event = row("ru").getTournament();
        var player = player("ru");
        when(bookingProperties.allows(player.getId())).thenReturn(true);
        connect(player);
        String view = "b:v:" + Long.toString(event.getId(), 36);
        click(view);
        assertThat(last().text()).contains("контакт");
        assertThat(observedOutcome(player.getId(), Reason.CONTACT_REQUIRED)).isEqualTo(1);
        player.setTelefono("+5491155551234");
        players.saveAndFlush(player);
        event.setTipo(TournamentType.AMERICANO);
        event.setCategoriaNivel(Nivel.C3);
        tournaments.saveAndFlush(event);
        click(view);
        assertThat(observedOutcome(player.getId(), Reason.LEVEL_REQUIRED)).isEqualTo(1);
        event.setEstado(TournamentStatus.CERRADO);
        tournaments.saveAndFlush(event);
        click(view);
        assertThat(observedOutcome(player.getId(), Reason.REGISTRATION_CLOSED)).isEqualTo(1);
        assertThat(bookingJourney.journey(Instant.now()).allTime().attemptPlayers()).isZero();
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId())).isEmpty();
    }

    @Test void independentObservationFailureDoesNotBreakThePreviousCatalog() {
        var player = bookingPlayer("en");
        connect(player);
        doThrow(new DataAccessResourceFailureException("fixture"))
                .when(bookingJourney).observe(any());
        click("b:home");
        assertThat(buttons()).extracting(Button::text).contains("Open court", "Training + games", "Tournaments");
        verify(bookingJourney).observe(any());
        assertThat(telegramProperties.automaticEnabled()).isFalse();
    }

    private long observedOutcome(long playerId, Reason reason) {
        return jdbc.queryForObject("SELECT count(*) FROM player_telegram_booking_steps WHERE player_id=? AND step='OUTCOME' AND reason=?",
                Long.class, playerId, reason.name());
    }

    @ParameterizedTest
    @CsvSource({"ru,Записаться на мероприятие", "es,Inscribirme a un evento", "en,Register for an event"})
    void bookingHomeUsesProfileLanguageAndKeepsOldNavigation(String language, String label) {
        var player = bookingPlayer(language);
        connect(player);
        assertThat(button("b:home").text()).isEqualTo(label);
        assertThat(buttons()).anyMatch(button -> "https://padel.example/players/dashboard".equals(button.url()));
        assertThat(buttons()).anyMatch(button -> "m:events:0".equals(button.callbackData()));
        click("m:events:0");
        assertThat(button("b:home").text()).isEqualTo(label);
    }

    @Test void expiredSignedCardForeignProfileAndHiddenOrClosedEventCannotCreateRegistration() {
        var event = row("ru").getTournament();
        var player = bookingPlayer("ru");
        connect(player);
        long realUser = userId;
        long issued = Instant.now().minusSeconds(901).getEpochSecond();
        PlayerTelegramBookingService target = AopTestUtils.getUltimateTargetObject(bookingService);
        PlayerTelegramBookingService.Review expired = ReflectionTestUtils.invokeMethod(
                target, "review", userId, event.getId().longValue(), issued);
        assertThat(expired).isNotNull();
        click(expired.actionData());
        assertThat(last().text()).contains("Новая запись пока не создана");
        String valid = buttonStarting("b:r:").callbackData();
        userId = IDS.incrementAndGet();
        var other = bookingPlayer("ru");
        other.setTelefono("+5491155551236");
        players.saveAndFlush(other);
        connect(other);
        click(valid);
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), other.getId())).isEmpty();
        userId = realUser;
        event.setVisibilidad(TournamentVisibility.SOLO_POR_ENLACE);
        tournaments.saveAndFlush(event);
        click(valid);
        assertThat(last().text()).contains("Сейчас записаться");
        event.setVisibilidad(TournamentVisibility.PUBLICO);
        event.setEstado(TournamentStatus.CERRADO);
        tournaments.saveAndFlush(event);
        click(valid);
        assertThat(last().text()).contains("Сейчас записаться");
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId())).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"3,THREE_HOURS,30000,3 часа", "5,FIVE_HOURS,40000,5 часов"})
    void selectedTariffIsFixedInRealRegistrationAndShownInOwnMenu(String selector, String code, String amount, String label) {
        var event = row("ru").getTournament();
        var player = bookingPlayer("ru");
        enableTariffs(event, player, CanchaBookingPricing.Offer.disabled(), false);
        when(tariffProperties.familyHintFor(event.getId())).thenReturn(true);
        connect(player);
        String view = "b:v:" + Long.toString(event.getId(), 36);
        click(view);
        assertThat(last().text()).contains("Семейный тариф", "50 000 песо");
        assertThat(buttons()).noneMatch(button -> button.callbackData() != null && button.callbackData().startsWith("b:r:"));
        click("b:p:" + Long.toString(event.getId(), 36) + ":" + selector);
        assertThat(last().text()).contains(label, amount + " ARS").doesNotContain("1000 ARS", "Стоимость зафиксирована");
        String action = buttonStarting("b:q:").callbackData();
        assertThat(action.getBytes(StandardCharsets.UTF_8)).hasSizeLessThanOrEqualTo(64);
        click(action);
        var saved = registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId()).orElseThrow();
        var cycle = prices.cycle(saved.getId(), saved.getCancellationVersion()).orElseThrow();
        assertThat(cycle.price().tariffCode()).isEqualTo(code);
        assertThat(cycle.price().finalAmount()).isEqualByComparingTo(amount);
        assertThat(cycle.channel()).isEqualTo(CanchaBookingPricing.Channel.TELEGRAM);
        assertThat(cycle.fixedAt()).isNotNull();
        assertThat(last().text()).contains(label, amount + " ARS");
        assertThat(payments.findByRegistrationId(saved.getId())).isEmpty();
        click(view);
        assertThat(last().text()).contains(label, amount + " ARS").doesNotContain("1000 ARS");
        click(action);
        assertThat(last().text()).contains("уже записан");
        assertThat(prices.cycles(event.getId())).hasSize(1);
        click("m:events:0");
        click(buttonStarting("m:v:" + Long.toString(saved.getId(), 36) + ":").callbackData());
        assertThat(last().text()).contains(label, amount + " ARS");
        tournamentService.cancelRegistration(event.getId(), player.getId(), "fixture cancellation");
        click(action);
        assertThat(last().text()).contains("Новая запись пока не создана");
        assertThat(saved.getIsActive()).isFalse();
        click(view);
        click("b:p:" + Long.toString(event.getId(), 36) + ":" + selector);
        click(buttonStarting("b:q:").callbackData());
        assertThat(prices.cycles(event.getId())).hasSize(2);
        assertThat(telegramProperties.automaticEnabled()).isFalse();
        assertThat(telegramProperties.dailySummaryEnabled()).isFalse();
    }

    @Test void personalPublicationShowsTariffsOnlyToItsTelegramProfile() {
        var event = row("ru").getTournament();
        var target = bookingPlayer("ru");
        enableTariffs(event, target, CanchaBookingPricing.Offer.disabled(), true);
        prices.publishPilot(event.getId(), 1, target.getId(), event.getOwnerId(), Instant.now());
        connect(target);
        long targetUser = userId;
        String view = "b:v:" + Long.toString(event.getId(), 36);
        String select = "b:p:" + Long.toString(event.getId(), 36) + ":5";
        click(view);
        assertThat(buttons()).anyMatch(button -> select.equals(button.callbackData()));
        click(select);
        String targetAction = buttonStarting("b:q:").callbackData();
        var other = bookingPlayer("ru");
        when(tariffProperties.allows(other.getId())).thenReturn(true);
        userId = IDS.incrementAndGet();
        connect(other);
        click(targetAction);
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), other.getId())).isEmpty();
        click(view);
        assertThat(buttons()).noneMatch(button -> select.equals(button.callbackData()));
        click(buttonStarting("b:r:").callbackData());
        var normal = registrations.findByTournamentIdAndPlayerId(event.getId(), other.getId()).orElseThrow();
        assertThat(prices.cycle(normal.getId(), 0).orElseThrow().price().tariffCode()).isEqualTo(CanchaBookingPricing.STANDARD);
        userId = targetUser;
        click(select);
        click(buttonStarting("b:q:").callbackData());
        assertThat(last().text()).contains("5 часов", "40000 ARS");
        assertThat(prices.configuration(event.getId())).isEmpty();
    }

    @Test void draftDoesNotEnableTariffSelectionOrChangeLegacyPrice() {
        var event = row("ru").getTournament();
        var player = bookingPlayer("ru");
        enableTariffs(event, player, CanchaBookingPricing.Offer.disabled(), true);
        connect(player);
        click("b:v:" + Long.toString(event.getId(), 36));
        assertThat(buttons()).noneMatch(button -> button.callbackData() != null && button.callbackData().startsWith("b:p:"));
        click(buttonStarting("b:r:").callbackData());
        var saved = registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId()).orElseThrow();
        assertThat(prices.cycle(saved.getId(), saved.getCancellationVersion()).orElseThrow().price().tariffCode())
                .isEqualTo(CanchaBookingPricing.STANDARD);
        assertThat(prices.configuration(event.getId())).isEmpty();
    }

    @Test void tariffPriceChangeAndTamperedSelectionRequireAnotherReview() {
        var event = row("ru").getTournament();
        var player = bookingPlayer("ru");
        enableTariffs(event, player, CanchaBookingPricing.Offer.disabled(), false);
        connect(player);
        String view = "b:v:" + Long.toString(event.getId(), 36);
        click("b:p:" + Long.toString(event.getId(), 36) + ":5");
        String action = buttonStarting("b:q:").callbackData();
        click(action.replace(":5:", ":3:"));
        assertThat(last().text()).contains("Новая запись пока не создана");
        var revised = new CanchaBookingPricing.Configuration(2, List.of(
                new CanchaBookingPricing.Tariff(CanchaBookingPricing.THREE_HOURS, 180, new BigDecimal("30000"), "ARS", true),
                new CanchaBookingPricing.Tariff(CanchaBookingPricing.FIVE_HOURS, 300, new BigDecimal("45000"), "ARS", true)),
                CanchaBookingPricing.Offer.disabled());
        prices.configure(event.getId(), 1, revised, event.getOwnerId(), Instant.now());
        click(action);
        assertThat(last().text()).contains("Новая запись пока не создана");
        assertThat(buttons()).anyMatch(button -> button.text().contains("45000 ARS"));
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId())).isEmpty();
        click(view);
        click("b:p:" + Long.toString(event.getId(), 36) + ":5");
        click(buttonStarting("b:q:").callbackData());
        assertThat(last().text()).contains("45000 ARS");
    }

    @Test void tariffQuoteCannotBeForwardedAndInactiveTariffCannotBeBooked() {
        var event = row("ru").getTournament();
        var first = bookingPlayer("ru");
        enableTariffs(event, first, CanchaBookingPricing.Offer.disabled(), false);
        connect(first);
        String select = "b:p:" + Long.toString(event.getId(), 36) + ":5";
        click(select);
        String action = buttonStarting("b:q:").callbackData();
        var second = bookingPlayer("ru");
        when(tariffProperties.allows(second.getId())).thenReturn(true);
        userId = IDS.incrementAndGet();
        connect(second);
        assertThat(bookingService.actor(userId)).hasValueSatisfying(profile -> assertThat(profile.id()).isEqualTo(second.getId()));
        click(action);
        assertThat(last().text()).contains("Новая запись пока не создана");
        click(select);
        String ownAction = buttonStarting("b:q:").callbackData();
        click(ownAction.substring(0, ownAction.lastIndexOf(':') + 1) + "forged-signature");
        assertThat(last().text()).contains("Новая запись пока не создана");
        var tariffs = List.of(
                new CanchaBookingPricing.Tariff(CanchaBookingPricing.THREE_HOURS, 180, new BigDecimal("30000"), "ARS", true),
                new CanchaBookingPricing.Tariff(CanchaBookingPricing.FIVE_HOURS, 300, new BigDecimal("40000"), "ARS", false));
        prices.configure(event.getId(), 1, new CanchaBookingPricing.Configuration(2, tariffs,
                CanchaBookingPricing.Offer.disabled()), event.getOwnerId(), Instant.now());
        click(ownAction);
        assertThat(buttons()).noneMatch(button -> select.equals(button.callbackData()));
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), first.getId())).isEmpty();
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), second.getId())).isEmpty();
    }

    @Test void eligibleEarlyPriceIsSavedWithTelegramChannelWithoutChangingPayment() {
        var event = row("ru").getTournament();
        var player = bookingPlayer("ru");
        var offer = new CanchaBookingPricing.Offer(true, new BigDecimal("10"), null,
                Instant.now().plusSeconds(3600), Set.of(CanchaBookingPricing.Channel.TELEGRAM),
                Set.of(CanchaBookingPricing.THREE_HOURS, CanchaBookingPricing.FIVE_HOURS));
        enableTariffs(event, player, offer, false);
        connect(player);
        click("b:v:" + Long.toString(event.getId(), 36));
        assertThat(last().text()).doesNotContain("РАННЕЕ БРОНИРОВАНИЕ");
        assertThat(last().entities()).isEmpty();
        when(earlyPrice.allows(player.getId())).thenReturn(true);
        click("b:v:" + Long.toString(event.getId(), 36));
        assertEarlyPriceEntities(last());
        assertThat(last().text()).contains("РАННЕЕ БРОНИРОВАНИЕ", "До ", "включительно", "После ", "30000 ARS", "40000 ARS");
        click("b:p:" + Long.toString(event.getId(), 36) + ":5");
        assertEarlyPriceEntities(last());
        assertThat(last().text()).contains("РАННЕЕ БРОНИРОВАНИЕ", "включительно", "После ");
        assertThat(last().text()).contains("36000 ARS", "40000 ARS").doesNotContain("Стоимость зафиксирована");
        click(buttonStarting("b:q:").callbackData());
        var saved = registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId()).orElseThrow();
        var cycle = prices.cycle(saved.getId(), saved.getCancellationVersion()).orElseThrow();
        assertThat(cycle.price().finalAmount()).isEqualByComparingTo("36000");
        assertThat(cycle.price().earlyBooking()).isTrue();
        assertThat(cycle.channel()).isEqualTo(CanchaBookingPricing.Channel.TELEGRAM);
        assertThat(payments.findByRegistrationId(saved.getId())).isEmpty();
        assertThat(last().entities()).isEmpty();
        assertThat(last().text()).contains("Стоимость зафиксирована", "36000 ARS")
                .doesNotContain("РАННЕЕ БРОНИРОВАНИЕ", "После ", "Применена ранняя цена");
    }

    private void assertEarlyPriceEntities(SentTelegramMessage message) {
        assertThat(message.entities()).hasSize(2).allSatisfy(entity -> assertThat(entity.type()).isEqualTo("bold"));
        var lines = message.entities().stream().map(entity ->
                message.text().substring(entity.offset(), entity.offset() + entity.length())).toList();
        assertThat(lines.get(0)).startsWith("🔥 ").contains("РАННЕЕ БРОНИРОВАНИЕ");
        assertThat(lines.get(1)).startsWith("⏳ До ").contains("включительно");
    }

    @Test void tariffDeadlineAndOldQuoteAreRecheckedWithoutClientPrice() {
        var event = row("ru").getTournament();
        var player = bookingPlayer("ru");
        var offer = new CanchaBookingPricing.Offer(true, new BigDecimal("10"), null,
                Instant.now().minusSeconds(5), Set.of(CanchaBookingPricing.Channel.TELEGRAM),
                Set.of(CanchaBookingPricing.THREE_HOURS, CanchaBookingPricing.FIVE_HOURS));
        enableTariffs(event, player, offer, false);
        when(earlyPrice.allows(player.getId())).thenReturn(true);
        connect(player);
        var target = AopTestUtils.getUltimateTargetObject(bookingService);
        PlayerTelegramBookingService.PricedReview old = ReflectionTestUtils.invokeMethod(target, "pricedReview", userId,
                event.getId().longValue(), "3", Instant.now().minusSeconds(10).getEpochSecond());
        assertThat(old).isNotNull();
        assertThat(old.choice().quote().price().finalAmount()).isEqualByComparingTo("27000");
        click(old.actionData());
        assertThat(last().text()).contains("Новая запись пока не создана")
                .doesNotContain("РАННЕЕ БРОНИРОВАНИЕ", "После ", "Применена ранняя цена", "27000 ARS");
        assertThat(last().entities()).isEmpty();
        assertThat(buttons()).anyMatch(button -> button.text().contains("30000 ARS"));
        PlayerTelegramBookingService.PricedReview expired = ReflectionTestUtils.invokeMethod(target, "pricedReview", userId,
                event.getId().longValue(), "3", Instant.now().minusSeconds(901).getEpochSecond());
        assertThat(expired).isNotNull();
        click(expired.actionData());
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId())).isEmpty();
    }

    @Test void tariffPilotAndLinkSessionAreCheckedAgainAndNoLegacyButtonIsOffered() {
        var event = row("ru").getTournament();
        var player = bookingPlayer("ru");
        enableTariffs(event, player, CanchaBookingPricing.Offer.disabled(), false);
        connect(player);
        String select = "b:p:" + Long.toString(event.getId(), 36) + ":3";
        click(select);
        String action = buttonStarting("b:q:").callbackData();
        jdbc.update("UPDATE player_telegram_connections SET linked_at=linked_at+INTERVAL '1 second' WHERE player_id=?", player.getId());
        click(action);
        assertThat(last().text()).contains("Новая запись пока не создана");
        click(select);
        action = buttonStarting("b:q:").callbackData();
        when(tariffProperties.allows(player.getId())).thenReturn(false);
        click(action);
        assertThat(buttons()).noneMatch(button -> button.callbackData() != null
                && (button.callbackData().startsWith("b:r:") || button.callbackData().startsWith("b:q:")));
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId())).isEmpty();
    }

    @Test void reserveTariffPriceIsPreliminaryAndRegistrationRollsBackWithPriceAndStatistics() {
        var event = row("ru").getTournament();
        event.setCupoMax(1);
        tournaments.saveAndFlush(event);
        var player = bookingPlayer("ru");
        enableTariffs(event, player, CanchaBookingPricing.Offer.disabled(), false);
        connect(player);
        click("b:p:" + Long.toString(event.getId(), 36) + ":5");
        assertThat(last().text()).contains("Предварительная стоимость", "по очереди");
        var parts = buttonStarting("b:q:").callbackData().split(":");
        entityManager.flush();
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            var savepoint = connection.setSavepoint();
            var result = bookingService.registerTariff(userId, event.getId(), parts[3], Long.parseLong(parts[4], 36), parts[5]);
            entityManager.flush();
            assertThat(result.result().status()).isEqualTo(RegistrationStatus.WAITLIST);
            assertThat(prices.cycle(result.registrationId(), result.version()).orElseThrow().fixedAt()).isNull();
            connection.rollback(savepoint);
            entityManager.clear();
            // ConnectionCallback<Void> требует null после проверки отката.
            return null;
        });
        assertThat(registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId())).isEmpty();
        assertThat(prices.cycles(event.getId())).isEmpty();
        assertThat(bookingStatistics.statistics(Instant.now()).allTime().registrations()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"es,3 horas,Tarifa familiar", "en,3 hours,Family rate"})
    void tariffLanguageComesFromProfileAndFamilyHintIsExplicitlyScoped(String language, String label, String hint) {
        var event = row(language).getTournament();
        var player = bookingPlayer(language);
        enableTariffs(event, player, CanchaBookingPricing.Offer.disabled(), false);
        connect(player);
        String view = "b:v:" + Long.toString(event.getId(), 36);
        click(view);
        assertThat(buttons()).anyMatch(button -> button.text().contains(label));
        assertThat(last().text()).doesNotContain(hint);
        when(tariffProperties.familyHintFor(event.getId())).thenReturn(true);
        click(view);
        assertThat(last().text()).contains(hint);
    }

    @ParameterizedTest
    @CsvSource({"3,false,30000,18", "5,false,40000,24", "3,true,28500,17", "5,true,38000,22.5"})
    void newFixedTariffBookingShowsPersonalPaymentDetailsAndTheExistingReceiptAction(String selector, boolean early,
            String amount, String usdt) {
        var event = row("ru").getTournament();
        var player = bookingPlayer("ru");
        var offer = early ? new CanchaBookingPricing.Offer(true, new BigDecimal("5"), null,
                Instant.now().plusSeconds(3600), Set.of(CanchaBookingPricing.Channel.TELEGRAM),
                Set.of(CanchaBookingPricing.THREE_HOURS, CanchaBookingPricing.FIVE_HOURS)) : CanchaBookingPricing.Offer.disabled();
        enableTariffs(event, player, offer, false);
        when(paymentProperties.allows(event.getOwnerId(), player.getId())).thenReturn(true);
        when(paymentProperties.bankAlias()).thenReturn("fixture.alias");
        when(paymentProperties.bybitUid()).thenReturn("000111");
        when(paymentProperties.usdt(any())).thenReturn(java.util.Optional.of(new BigDecimal(usdt)));
        when(receiptProperties.pilotPlayerId()).thenReturn(player.getId());
        when(receiptProperties.pilotTournamentId()).thenReturn(event.getId());
        connect(player);
        click("b:p:" + Long.toString(event.getId(), 36) + ":" + selector);
        assertThat(last().text()).doesNotContain("fixture.alias", "Bybit ID");
        String register = buttonStarting("b:q:").callbackData();
        click(register);
        assertThat(last().text()).contains("основной состав", "fixture.alias", "Bybit ID: 000111", usdt.replace('.', ',') + " USDT");
        assertThat(last().text().replaceAll("[\\s\\p{Z}]+", "")).contains(amount + "ARS");
        var registration = registrations.findByTournamentIdAndPlayerId(event.getId(), player.getId()).orElseThrow();
        var cycle = prices.cycle(registration.getId(), registration.getCancellationVersion()).orElseThrow();
        assertThat(cycle.price().finalAmount()).isEqualByComparingTo(amount);
        assertThat(cycle.price().currency()).isEqualTo("ARS");
        assertThat(payments.findByRegistrationId(registration.getId())).isEmpty();
        String upload = buttonStarting("r:").callbackData();
        assertThat(upload).isEqualTo("r:" + Long.toString(registration.getId(), 36) + ":" + Long.toString(registration.getCancellationVersion(), 36));
        when(eventPaymentProperties.allows(player.getId())).thenReturn(true);
        click("m:events:0");
        click(buttonStarting("m:v:").callbackData());
        String payment = buttonStarting("m:p:").callbackData();
        click(payment);
        assertThat(last().text()).contains("Оплата и реквизиты", "fixture.alias", usdt.replace('.', ',') + " USDT");
        assertThat(buttonStarting("r:").callbackData()).isEqualTo(upload);
        click(buttonStarting("m:v:").callbackData());
        assertThat(buttonStarting("m:p:").callbackData()).isEqualTo(payment);
        when(eventPaymentProperties.allows(player.getId())).thenReturn(false);
        click(payment);
        assertThat(last().text()).doesNotContain("fixture.alias", "USDT");
        when(eventPaymentProperties.allows(player.getId())).thenReturn(true);
        click(register);
        assertThat(last().text()).contains("уже записан").doesNotContain("fixture.alias", "Bybit ID");
        click(upload);
        assertThat(last().text()).contains("фото или PDF чека", "Я прикреплю", event.getNombre());
        tournamentService.cancelRegistration(event.getId(), player.getId(), "fixture receipt version");
        click(payment);
        assertThat(last().text()).doesNotContain("fixture.alias", "USDT");
        click("b:p:" + Long.toString(event.getId(), 36) + ":" + selector);
        click(buttonStarting("b:q:").callbackData());
        assertThat(buttonStarting("r:").callbackData()).isNotEqualTo(upload);
        click(payment);
        assertThat(last().text()).doesNotContain("fixture.alias", "USDT");
        click(upload);
        assertThat(last().text()).doesNotContain("Я прикреплю");
        assertThat(payments.findByRegistrationId(registration.getId())).isEmpty();
        assertThat(telegramProperties.automaticEnabled()).isFalse();
        assertThat(telegramProperties.dailySummaryEnabled()).isFalse();
    }

    @Test void paymentFromAnExistingWebRegistrationCannotBeForwardedOrUsedAfterTheStartChanges() {
        var registration = row("ru");
        var player = registration.getPlayer();
        var event = registration.getTournament();
        var at = Instant.now();
        var starts = event.getFechaInicio().atTime(event.getHoraInicio()).atZone(ZoneId.of("America/Argentina/Buenos_Aires")).toInstant();
        var price = new CanchaBookingPricing.Price(CanchaBookingPricing.FIVE_HOURS, 300, new BigDecimal("40000"), "ARS",
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("40000"), 1, false, null);
        prices.create(new CanchaBookingStore.Cycle(registration.getId(), registration.getCancellationVersion(), event.getId(),
                player.getId(), at, starts, CanchaBookingPricing.Channel.WEB, RegistrationStatus.CONFIRMED, price, at, null),
                CanchaBookingPricing.Action.REGISTERED, at);
        when(eventPaymentProperties.allows(player.getId())).thenReturn(true);
        when(paymentProperties.allows(event.getOwnerId(), player.getId())).thenReturn(true);
        when(paymentProperties.bankAlias()).thenReturn("fixture.alias");
        when(paymentProperties.bybitUid()).thenReturn("000111");
        when(paymentProperties.usdt(any())).thenReturn(java.util.Optional.of(new BigDecimal("24")));
        when(receiptProperties.pilotPlayerId()).thenReturn(player.getId());
        when(receiptProperties.pilotTournamentId()).thenReturn(event.getId());
        connect(player);
        click("m:events:0");
        click(buttonStarting("m:v:").callbackData());
        String payment = buttonStarting("m:p:").callbackData();
        var saved = prices.cycle(registration.getId(), registration.getCancellationVersion());
        click(payment);
        assertThat(last().text()).contains("Оплата и реквизиты", "fixture.alias", "24 USDT");
        assertThat(buttonStarting("r:").callbackData()).isEqualTo("r:" + Long.toString(registration.getId(), 36) + ":"
                + Long.toString(registration.getCancellationVersion(), 36));
        click(payment);
        assertThat(last().text()).contains("fixture.alias", "24 USDT");
        assertThat(prices.cycle(registration.getId(), registration.getCancellationVersion())).isEqualTo(saved);
        assertThat(payments.findByRegistrationId(registration.getId())).isEmpty();
        assertThat(requests.findCurrent(registration.getId())).isEmpty();
        event.setHoraInicio(event.getHoraInicio().plusHours(1));
        tournaments.saveAndFlush(event);
        click(payment);
        assertThat(last().text()).doesNotContain("fixture.alias", "USDT");
        var other = player("ru");
        when(eventPaymentProperties.allows(other.getId())).thenReturn(true);
        when(paymentProperties.allows(event.getOwnerId(), other.getId())).thenReturn(true);
        userId = IDS.incrementAndGet();
        connect(other);
        click(payment);
        assertThat(last().text()).doesNotContain("fixture.alias", "USDT");
    }

    private void enableTariffs(Tournament event, PlayerPadel player, CanchaBookingPricing.Offer offer, boolean draft) {
        when(tariffProperties.allows(player.getId())).thenReturn(true);
        var configuration = new CanchaBookingPricing.Configuration(1, CanchaBookingPricing.standardTariffs(), offer);
        if (draft) prices.saveDraft(event.getId(), 0, configuration, event.getOwnerId(), Instant.now());
        else prices.configure(event.getId(), 0, configuration, event.getOwnerId(), Instant.now());
    }

    private PlayerPadel bookingPlayer(String language) {
        var player = player(language);
        player.setTelefono("+5491155%06d".formatted(player.getId()));
        players.saveAndFlush(player);
        when(bookingProperties.allows(player.getId())).thenReturn(true);
        return player;
    }

    private void connect(PlayerPadel player) {
        observedPlayers.add(player.getId());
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
