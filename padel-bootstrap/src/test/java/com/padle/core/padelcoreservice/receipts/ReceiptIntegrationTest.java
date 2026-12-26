package com.padle.core.padelcoreservice.receipts;

import com.padle.core.application.identity.AccountOperationRejected;
import com.padle.core.application.receipts.ReceiptData.*;
import com.padle.core.application.receipts.ReceiptIntake;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.receipts.ReceiptStore;
import com.padle.core.application.registration.ManualPaymentCommands.Confirmation;
import com.padle.core.application.registration.PaymentMethod;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramApi.Result;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.integrations.telegram.PlayerTelegramReceipts;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.model.*;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.padelcoreservice.support.OwnerFixtures;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.PaymentRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static com.padle.core.padelcoreservice.support.PlayerFixtures.playerUser;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"telegram.enabled=false", "app.scheduling.enabled=false",
        "telegram.players.enabled=true", "telegram.players.pilot-enabled=false", "telegram.players.receipts.enabled=true",
        "telegram.players.receipts.pilot-enabled=false"})
@AutoConfigureMockMvc
@Transactional
class ReceiptIntegrationTest {
    @MockitoBean ReceiptProperties receiptProperties;
    @Autowired ReceiptIntake intake;
    @Autowired ReceiptStore store;
    @MockitoSpyBean ReceiptStorage storage;
    @MockitoBean PlayerTelegramApi telegram;
    @Autowired JdbcClient jdbc;
    @Autowired ReceiptReviewService reviews;
    @Autowired TournamentRepository events;
    @Autowired TournamentRegistrationRepository registrations;
    @Autowired PlayerRepository players;
    @Autowired OwnerFixtures owners;
    @Autowired ClubRepository clubs;
    @Autowired PaymentRepository payments;
    @Autowired MockMvc mvc;
    @Autowired PlayerTelegramReceipts botReceipts;
    private static final File FILE = new File("application/pdf", "%PDF-1.7\nsynthetic receipt".getBytes(StandardCharsets.US_ASCII));

    @BeforeEach void generalReceiptScopeForExistingScenarios() {
        when(receiptProperties.enabled()).thenReturn(true);
        when(receiptProperties.pilotEnabled()).thenReturn(false);
    }

    @Test void independentPilotProtectsButtonsUploadsAndAttachingAfterScopeChanges() {
        var owner = owner(); var allowed = row(owner); var outsider = row(owner);
        when(receiptProperties.pilotEnabled()).thenReturn(true);
        when(receiptProperties.pilotPlayerId()).thenReturn(allowed.getPlayer().getId());
        when(receiptProperties.pilotTournamentId()).thenReturn(allowed.getTournament().getId());
        assertThat(botReceipts.confirmationButtons(allowed.getTournament().getId(), allowed.getPlayer().getId(),
                allowed.getPlayer().getLocale())).hasSize(1);
        assertThat(botReceipts.confirmationButtons(outsider.getTournament().getId(), outsider.getPlayer().getId(),
                outsider.getPlayer().getLocale())).isEmpty();
        assertThatThrownBy(() -> intake.receive(11901, outsider.getPlayer().getId(), 34567, "fixture-file"))
                .isInstanceOf(AccountOperationRejected.class);
        var upload = intake.receive(11902, allowed.getPlayer().getId(), 34567, "fixture-file");
        when(receiptProperties.pilotTournamentId()).thenReturn(outsider.getTournament().getId());
        assertThatThrownBy(() -> intake.attach(upload.id(), allowed.getPlayer().getId(), 34567,
                allowed.getId(), allowed.getCancellationVersion(), FILE)).isInstanceOf(AccountOperationRejected.class);
        assertThat(store.list(allowed.getTournament().getId())).isEmpty();
        when(receiptProperties.pilotTournamentId()).thenReturn(allowed.getTournament().getId());
        var receipt = intake.attach(upload.id(), allowed.getPlayer().getId(), 34567,
                allowed.getId(), allowed.getCancellationVersion(), FILE);
        assertThat(receipt.state()).isEqualTo(State.PENDING);
        assertThat(payments.findByRegistrationId(allowed.getId())).isEmpty();
    }

    private Owner owner() {
        return owners.saveAndFlush(Owner.builder().email(UUID.randomUUID()+"@example.test").password("fixture")
                .firstName("Учебный").lastName("Организатор").role(OwnerRole.ORGANIZER).isActive(true).build());
    }
    private TournamentRegistration row(Owner owner) {
        var club = clubs.saveAndFlush(Club.builder().nombre("Учебный клуб " + UUID.randomUUID()).isActive(true).build());
        var event = events.saveAndFlush(Tournament.builder().nombre("Учебное мероприятие").ownerId(owner.getId()).clubId(club.getId())
                .fechaInicio(LocalDate.now().plusDays(1)).horaInicio(LocalTime.NOON).tipo(TournamentType.CANCHA_ABIERTA)
                .modalidad(Modalidad.INDIVIDUAL).generoFormato(GenderFormat.MIXTO).categoriaNivel(Nivel.TODOS)
                .cupoMax(8).precio(new BigDecimal("1000")).moneda("ARS").estado(TournamentStatus.REGISTRO_ABIERTO)
                .contactoOrganizador("fixture@example.test").build());
        var player = players.saveAndFlush(PlayerPadel.builder().nombre("Учебный").apellido("Игрок")
                .email(UUID.randomUUID()+"@example.test").passwordHash("fixture").nivelJugador(Nivel.C7)
                .activo(true).emailConfirmado(true).preferredLocale("ru").build());
        return registrations.saveAndFlush(TournamentRegistration.builder().tournament(event).player(player)
                .status(RegistrationStatus.CONFIRMED).isActive(true).position(1).build());
    }
    private Receipt receipt(TournamentRegistration row, long update) {
        var upload = intake.receive(update,row.getPlayer().getId(),34567,"fixture-file");
        return intake.attach(upload.id(),row.getPlayer().getId(),34567,row.getId(),row.getCancellationVersion(),FILE);
    }
    private String url(TournamentRegistration row, UUID receipt) {
        return "/api/admin/tournaments/"+row.getTournament().getId()+"/receipts/"+receipt;
    }

    @Test void organizerCanReviewReceivedReceiptAfterTheUploadWindowCloses() {
        var owner = owner();
        var row = row(owner);
        var start = ZonedDateTime.now(ZoneId.of("America/Argentina/Buenos_Aires")).minusHours(2);
        var event = row.getTournament();
        event.setFechaInicio(start.toLocalDate());
        event.setHoraInicio(start.toLocalTime());
        event.setDurationMinutes(60);
        event.setEstado(TournamentStatus.FINALIZADO);
        events.saveAndFlush(event);
        var received = receipt(row, 11915);
        assertThat(received.state()).isEqualTo(State.PENDING);
        assertThat(payments.findByRegistrationId(row.getId())).isEmpty();
        event.setFechaInicio(start.minusDays(2).toLocalDate());
        events.saveAndFlush(event);
        assertThatThrownBy(() -> intake.receive(11916, row.getPlayer().getId(), 34567, "another-file"))
                .isInstanceOf(AccountOperationRejected.class);
        assertThat(reviews.file(owner, event.getId(), received.id()).content()).isEqualTo(FILE.content());
        var accepted = reviews.accept(owner, event.getId(), received.id(),
                new Confirmation(new BigDecimal("1000"), "ARS", PaymentMethod.BANK_TRANSFER));
        assertThat(accepted.state()).isEqualTo(State.ACCEPTED);
        assertThat(payments.findByRegistrationId(row.getId())).hasSize(1);
    }

    @Test void receiptTargetBelongsToTheCurrentConnectionAndIsConsumedOnlyForANewUpload() {
        var row = row(owner());
        var linkedAt = OffsetDateTime.now().minusMinutes(1);
        long player = row.getPlayer().getId();
        long chat = 34568;
        var expected = new Target(row.getId(), row.getCancellationVersion());

        intake.selectTarget(player, chat, linkedAt, expected.registrationId(), expected.version());
        assertThat(intake.receive(11951, player, chat, "file-old-session",
                Optional.of(linkedAt.minusHours(1))).target()).isEmpty();
        assertThat(intake.receive(11952, player, chat, "file-targeted", Optional.of(linkedAt)).target()).contains(expected);

        intake.selectTarget(player, chat, linkedAt, expected.registrationId(), expected.version());
        assertThat(intake.receive(11951, player, chat, "file-old-session", Optional.of(linkedAt)).target()).isEmpty();
        assertThat(intake.receive(11952, player, chat, "file-targeted", Optional.of(linkedAt)).target()).contains(expected);
        assertThat(intake.receive(11953, player, chat, "file-targeted-new", Optional.of(linkedAt)).target()).contains(expected);
        assertThat(intake.receive(11954, player, chat, "file-no-target", Optional.of(linkedAt)).target()).isEmpty();
    }

    @Test void receivingAndDeduplicatingAFileNeverConfirmsPayment() {
        var owner = owner(); var row = row(owner);
        var first = receipt(row,11001); var second = receipt(row,11002);
        assertThat(first.id()).isEqualTo(second.id());
        assertThat(store.list(row.getTournament().getId())).hasSize(1);
        assertThat(first.state()).isEqualTo(State.PENDING);
        assertThat(payments.findByRegistrationId(row.getId())).isEmpty();
    }
    @Test void approvalCreatesOnePaymentAndKeepsAttendanceAndParticipation() throws Exception {
        var owner = owner(); var row = row(owner);
        row.setAttended(true); row.setParticipationConfirmed(true); registrations.saveAndFlush(row);
        var receipt = receipt(row,11003);
        String payload = "{\"amount\":1000,\"currency\":\"ARS\",\"method\":\"BANK_TRANSFER\"}";
        for (int repeat = 0; repeat < 2; repeat++) {
            mvc.perform(post(url(row,receipt.id())+"/accept").with(user(owner)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(payload))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ACCEPTED"));
        }
        assertThat(payments.findByRegistrationId(row.getId())).singleElement().satisfies(payment -> {
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PAID);
            assertThat(payment.getAmount()).isEqualByComparingTo("1000");
        });
        assertThat(registrations.findById(row.getId()).orElseThrow().getAttended()).isTrue();
        assertThat(row.getParticipationConfirmed()).isTrue();
    }
    @Test void anOldCycleCannotPayANewRegistration() {
        var owner = owner(); var row = row(owner); var receipt = receipt(row,11004);
        row.setCancellationVersion(1L); registrations.saveAndFlush(row);
        assertThatThrownBy(() -> reviews.accept(owner,row.getTournament().getId(),receipt.id(),
                new Confirmation(new BigDecimal("1000"),"ARS",PaymentMethod.BANK_TRANSFER))).isInstanceOf(AccountException.class);
        assertThat(payments.findByRegistrationId(row.getId())).isEmpty();
    }
    @Test void rejectingAReceiptDoesNotCreatePaymentAndRetainsTheReason() {
        var owner = owner(); var row = row(owner); var receipt = receipt(row,11005);
        var rejected = reviews.reject(owner,row.getTournament().getId(),receipt.id(),"Нужен итоговый чек");
        assertThat(rejected.state()).isEqualTo(State.REJECTED);
        assertThat(rejected.rejectionReason()).isEqualTo("Нужен итоговый чек");
        assertThat(payments.findByRegistrationId(row.getId())).isEmpty();
    }

    @Test void failureWritingDecisionRollsBackPaymentAndKeepsReceiptPending() {
        var owner = owner(); var row = row(owner); var receipt = receipt(row,11008);
        long registrationId = row.getId();
        long playerId = row.getPlayer().getId();
        long tournamentId = row.getTournament().getId();
        long clubId = row.getTournament().getClubId();
        long ownerId = owner.getId();
        TestTransaction.flagForCommit();
        TestTransaction.end();
        try {
            doAnswer(invocation -> {
                assertThat(payments.findByRegistrationId(registrationId)).hasSize(1);
                throw new IllegalStateException("Ошибка записи решения");
            })
                    .when(storage).review(org.mockito.ArgumentMatchers.eq(receipt.id()),
                            org.mockito.ArgumentMatchers.eq(State.ACCEPTED), org.mockito.ArgumentMatchers.eq(ownerId),
                            org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.isNull());
            assertThatThrownBy(() -> reviews.accept(owner, tournamentId, receipt.id(),
                    new Confirmation(new BigDecimal("1000"), "ARS", PaymentMethod.BANK_TRANSFER)))
                    .hasRootCauseInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Ошибка записи решения");
            assertThat(payments.findByRegistrationId(registrationId)).isEmpty();
            assertThat(store.require(tournamentId, receipt.id(), false).state()).isEqualTo(State.PENDING);
        } finally {
            cleanupCommittedReceipt(receipt.id(), registrationId, tournamentId, playerId, clubId, ownerId);
        }
    }

    @Test void approvalAuditsTheOrganizerAndDeliversOnlyAfterCommitEvenOnRetry() {
        var owner = owner();
        var row = row(owner);
        var receipt = receipt(row,11009);
        long tournamentId = row.getTournament().getId();
        long clubId = row.getTournament().getClubId();
        long registrationId = row.getId();
        long playerId = row.getPlayer().getId();
        long requestedChatId = 3_192_700_000L + playerId;
        String deliveryKey = "receipt-review:" + receipt.id();
        jdbc.sql("INSERT INTO player_telegram_connections (player_id, user_id, chat_id) VALUES (:player, :chat, :chat)")
                .param("player", playerId).param("chat", requestedChatId).update();
        when(telegram.available()).thenReturn(true);
        when(telegram.send(eq(requestedChatId), anyString(), anyList())).thenReturn(new Result("SENT", 1827L));
        var confirmation = new Confirmation(new BigDecimal("1000"), "ARS", PaymentMethod.BANK_TRANSFER);
        TestTransaction.flagForCommit();
        TestTransaction.end();
        try {
            TestTransaction.start();
            assertThat(reviews.accept(owner, tournamentId, receipt.id(), confirmation).state()).isEqualTo(State.ACCEPTED);
            assertThat(deliveryState(deliveryKey)).isEmpty();
            verifyNoInteractions(telegram);
            TestTransaction.flagForRollback();
            TestTransaction.end();

            assertThat(store.require(tournamentId, receipt.id(), false).state()).isEqualTo(State.PENDING);
            assertThat(payments.findByRegistrationId(registrationId)).isEmpty();
            assertThat(deliveryState(deliveryKey)).isEmpty();
            verifyNoInteractions(telegram);

            TestTransaction.start();
            var accepted = reviews.accept(owner, tournamentId, receipt.id(), confirmation);
            assertThat(reviews.accept(owner, tournamentId, receipt.id(), confirmation)).isEqualTo(accepted);
            assertThat(accepted.reviewedAt()).isNotNull();
            assertThat(jdbc.sql("SELECT reviewed_by FROM payment_receipts WHERE id = :id")
                    .param("id", receipt.id()).query(Long.class).single()).isEqualTo(owner.getId());
            assertThat(deliveryState(deliveryKey)).isEmpty();
            TestTransaction.flagForCommit();
            TestTransaction.end();

            assertThat(deliveryState(deliveryKey)).containsExactly("SENT");
            assertThat(reviews.accept(owner, tournamentId, receipt.id(), confirmation)).isEqualTo(accepted);
            assertThat(deliveryState(deliveryKey)).containsExactly("SENT");
            verify(telegram).send(eq(requestedChatId), anyString(), anyList());
            assertThat(payments.findByRegistrationId(registrationId)).singleElement()
                    .satisfies(payment -> assertThat(payment.getId()).isEqualTo(accepted.paymentId()));
        } finally {
            if (TestTransaction.isActive()) {
                TestTransaction.flagForRollback();
                TestTransaction.end();
            }
            cleanupCommittedReceipt(receipt.id(), registrationId, tournamentId, playerId, clubId, owner.getId());
        }
    }

    private List<String> deliveryState(String key) {
        return jdbc.sql("SELECT state FROM player_telegram_deliveries WHERE dedupe_key = :key")
                .param("key", key).query(String.class).list();
    }

    private void cleanupCommittedReceipt(UUID receipt, long registration, long tournament, long player, long club, long owner) {
        TestTransaction.start();
        jdbc.sql("DELETE FROM player_telegram_deliveries WHERE dedupe_key = :key").param("key", "receipt-review:" + receipt).update();
        jdbc.sql("DELETE FROM telegram_receipt_uploads WHERE receipt_id = :id").param("id", receipt).update();
        jdbc.sql("DELETE FROM payment_receipts WHERE id = :id").param("id", receipt).update();
        jdbc.sql("DELETE FROM marketing_events_db WHERE registration_id = :id").param("id", registration).update();
        jdbc.sql("""
                DELETE FROM marketing_payment_progress_db
                WHERE payment_id IN (SELECT id FROM payments_db WHERE registration_id = :id)
                """).param("id", registration).update();
        jdbc.sql("DELETE FROM payments_db WHERE registration_id = :id").param("id", registration).update();
        jdbc.sql("DELETE FROM marketing_paid_slots_db WHERE registration_id = :id").param("id", registration).update();
        jdbc.sql("DELETE FROM marketing_registrations_db WHERE registration_id = :id").param("id", registration).update();
        jdbc.sql("DELETE FROM tournament_registrations_db WHERE id = :id").param("id", registration).update();
        jdbc.sql("DELETE FROM tournaments_db WHERE id = :id").param("id", tournament).update();
        jdbc.sql("DELETE FROM player_padel_db WHERE id = :id").param("id", player).update();
        jdbc.sql("DELETE FROM club_db WHERE id = :id").param("id", club).update();
        jdbc.sql("DELETE FROM owners_db WHERE id = :id").param("id", owner).update();
        TestTransaction.flagForCommit();
        TestTransaction.end();
    }

    @Test void fileAndReviewRequireTheCorrectOrganizerAndCsrf() throws Exception {
        var owner = owner(); var other = owner(); var row = row(owner); var receipt = receipt(row,11006);
        mvc.perform(get(url(row,receipt.id())+"/file").with(user(other))).andExpect(status().isForbidden());
        mvc.perform(get(url(row,receipt.id())+"/file").with(playerUser(row.getPlayer()))).andExpect(status().isForbidden());
        mvc.perform(post(url(row,receipt.id())+"/reject").with(user(owner)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"fixture\"}")).andExpect(status().isForbidden());
        mvc.perform(get(url(row,receipt.id())+"/file").with(user(owner))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(header().string("X-Content-Type-Options","nosniff"))
                .andExpect(content().bytes(FILE.content()));
    }
    @Test void aForeignPlayerCannotUseAnUploadChoice() {
        var owner = owner(); var row = row(owner); var foreign = row(owner);
        var upload = intake.receive(11007,row.getPlayer().getId(),34567,"fixture-file");
        assertThatThrownBy(() -> intake.attach(upload.id(),foreign.getPlayer().getId(),34567,
                row.getId(),row.getCancellationVersion(),FILE)).isInstanceOf(AccountOperationRejected.class);
        assertThat(store.list(row.getTournament().getId())).isEmpty();
    }

    @Test void paymentPageRendersTheRealReceiptFragmentWithLocalizedLabels() throws Exception {
        var owner = owner(); var row = row(owner);
        mvc.perform(get("/admin/tournaments/"+row.getTournament().getId()+"/payments?lang=ru").with(user(owner)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"payment-receipts\"")))
                .andExpect(content().string(containsString("Чеки участников")))
                .andExpect(content().string(containsString("Подтвердить оплату")))
                .andExpect(content().string(containsString("data-receipt-registration=\""+row.getId()+"\"")));
    }
}
