package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.PaymentMethod;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.dto.ParticipationDtos.Decision;
import com.padle.core.padelcoreservice.controller.view.PaymentManagementController;
import com.padle.core.padelcoreservice.controller.view.PaymentManagementController.PaymentRowForm;
import com.padle.core.padelcoreservice.controller.view.PaymentManagementController.PaymentUpdateForm;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.tournament.Payment;
import com.padle.core.persistence.tournament.PaymentRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@SpringBootTest(properties = {"telegram.enabled=false", "telegram.players.enabled=false", "app.scheduling.enabled=false"})
@Transactional
class TournamentParticipationTelegramIntegrationTest {
    @Autowired TournamentParticipationService service;
    @Autowired ParticipationRequestStore requests;
    @Autowired PlayerRepository players;
    @Autowired ClubRepository clubs;
    @Autowired TournamentRepository tournaments;
    @Autowired TournamentRegistrationRepository registrations;
    @Autowired PaymentService payments;
    @Autowired TournamentService tournamentService;
    @Autowired PaymentRepository paymentRows;
    @Autowired PaymentAttendanceWorkflow attendanceWorkflow;
    @Autowired EntityManager entityManager;
    @Autowired JdbcTemplate jdbc;

    private record Fixture(UUID requestId, long registrationId, long playerId, long tournamentId, long start) {}

    @Test
    void ownConfirmationIsRolledBackToSavepointAndCanBeRepeated() {
        var fixture = fixture();
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            var savepoint = connection.setSavepoint();
            assertThat(service.confirmTelegram(fixture.requestId(), fixture.playerId(), fixture.start()).status())
                    .isEqualTo(ParticipationStatus.CONFIRMED);
            entityManager.flush();
            assertState(fixture, "CONFIRMED", fixture.playerId());
            connection.rollback(savepoint);
            entityManager.clear();
            return null;
        });
        assertState(fixture, "PENDING", null);
        assertThat(service.confirmTelegram(fixture.requestId(), fixture.playerId(), fixture.start()).status())
                .isEqualTo(ParticipationStatus.CONFIRMED);
        entityManager.flush();
        assertState(fixture, "CONFIRMED", fixture.playerId());
        assertThat(service.confirmTelegram(fixture.requestId(), fixture.playerId(), fixture.start()).status())
                .isEqualTo(ParticipationStatus.CONFIRMED);
        assertState(fixture, "CONFIRMED", fixture.playerId());
    }

    @Test
    void anotherPlayerCannotConfirmAndTheStoredRequestRemainsPending() {
        var fixture = fixture();
        var stranger = player();
        assertThatThrownBy(() -> service.confirmTelegram(fixture.requestId(), stranger.getId(), fixture.start()))
                .isInstanceOf(AccountException.class);
        entityManager.flush();
        assertState(fixture, "PENDING", null);
    }

    @Test
    void paymentListShowsTheConfirmedMarkWithoutAttendanceOrPayment() {
        var fixture = fixture();
        service.answer(fixture.requestId(), fixture.playerId(), Decision.CONFIRM, false);
        entityManager.flush();
        entityManager.clear();

        assertState(fixture, "CONFIRMED", fixture.playerId());
        var rows = payments.getPaymentManagementData(fixture.tournamentId());
        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.getParticipationConfirmed()).isTrue();
            assertThat(row.getAttended()).isFalse();
            assertThat(row.isHasPayment()).isFalse();
            assertThat(row.getPosition()).isEqualTo(1);
        });
    }

    @Test
    void confirmationPreservesExistingArrivalAndPaidAmount() {
        var fixture = fixture();
        var row = registrations.findById(fixture.registrationId()).orElseThrow();
        row.setAttended(true);
        row.setAttendedAt(LocalDateTime.now().minusHours(1).withNano(0));
        var arrival = row.getAttendedAt();
        var paid = paymentRows.saveAndFlush(Payment.builder().registration(row).amount(new BigDecimal("12000.00"))
                .currency("ARS").status(PaymentStatus.PAID).paymentMethod(PaymentMethod.CASH).build());

        service.confirmTelegram(fixture.requestId(), fixture.playerId(), fixture.start());
        entityManager.flush();
        entityManager.clear();

        var stored = registrations.findById(row.getId()).orElseThrow();
        assertThat(stored.getParticipationConfirmed()).isTrue();
        assertThat(stored.getAttended()).isTrue();
        assertThat(stored.getAttendedAt()).isEqualTo(arrival);
        assertThat(paymentRows.findById(paid.getId())).hasValueSatisfying(payment -> {
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PAID);
            assertThat(payment.getAmount()).isEqualByComparingTo("12000.00");
            assertThat(payment.getPaymentMethod()).isEqualTo(PaymentMethod.CASH);
        });
    }

    @Test
    void pairMembersConfirmOnlyTheirOwnRows() {
        var first = fixture();
        var row = registrations.findById(first.registrationId()).orElseThrow();
        var event = row.getTournament();
        event.setModalidad(Modalidad.DOBLES);
        event.setTipo(TournamentType.AMERICANO_TEAMS);
        var secondPlayer = player();
        var booking = UUID.randomUUID();
        row.setIsDoubleRegistration(true);
        row.setMainPlayerId(first.playerId());
        row.setPartner(secondPlayer);
        row.setPairBookingId(booking);
        var secondRow = registrations.saveAndFlush(TournamentRegistration.builder().tournament(event)
                .player(secondPlayer).partner(row.getPlayer()).mainPlayerId(first.playerId())
                .pairBookingId(booking).isDoubleRegistration(true).isActive(true)
                .status(RegistrationStatus.CONFIRMED).position(2).build());
        var secondRequest = requests.open(secondRow.getId(), null, Trigger.ORGANIZER, OffsetDateTime.now()).orElseThrow();
        var second = new Fixture(secondRequest, secondRow.getId(), secondPlayer.getId(), event.getId(), first.start());

        service.confirmTelegram(first.requestId(), first.playerId(), first.start());
        entityManager.flush();
        entityManager.clear();
        assertState(first, "CONFIRMED", first.playerId());
        assertState(second, "PENDING", null);
        assertThat(payments.getPaymentManagementData(first.tournamentId())).hasSize(2)
                .allSatisfy(payment -> {
                    assertThat(payment.getAttended()).isFalse();
                    assertThat(payment.isHasPayment()).isFalse();
                    assertThat(payment.getParticipationConfirmed()).isEqualTo(payment.getPlayerId().equals(first.playerId()));
                });

        service.confirmTelegram(second.requestId(), second.playerId(), second.start());
        entityManager.flush();
        assertState(second, "CONFIRMED", second.playerId());
        assertState(first, "CONFIRMED", first.playerId());
    }

    @Test
    void cancellationAndNewRegistrationDoNotInheritTheOldMark() {
        var fixture = fixture();
        service.confirmTelegram(fixture.requestId(), fixture.playerId(), fixture.start());
        entityManager.flush();
        tournamentService.cancelRegistration(fixture.tournamentId(), fixture.playerId(), "Учебная отмена");
        entityManager.flush();
        assertThat(registrations.findById(fixture.registrationId()).orElseThrow().getParticipationConfirmed()).isFalse();

        tournamentService.registerPlayer(fixture.tournamentId(), fixture.playerId());
        entityManager.flush();
        var currentId = requests.open(fixture.registrationId(), null, Trigger.ORGANIZER, OffsetDateTime.now()).orElseThrow();
        var current = new Fixture(currentId, fixture.registrationId(), fixture.playerId(), fixture.tournamentId(), fixture.start());
        assertThat(service.confirmTelegram(fixture.requestId(), fixture.playerId(), fixture.start()).outdated()).isTrue();
        entityManager.flush();
        assertState(current, "PENDING", null);
        service.confirmTelegram(current.requestId(), current.playerId(), current.start());
        entityManager.flush();
        assertState(current, "CONFIRMED", current.playerId());
    }

    @Test
    void obsoleteStartCannotSetTheMark() {
        var fixture = fixture();
        assertThatThrownBy(() -> service.confirmTelegram(fixture.requestId(), fixture.playerId(), fixture.start() - 3600))
                .isInstanceOf(AccountException.class);
        entityManager.flush();
        assertState(fixture, "PENDING", null);
    }

    @Test
    void unchangedOldPaymentFormKeepsTheNewTelegramConfirmationAndManualEditStillWorks() {
        var fixture = fixture();
        var formRow = new PaymentRowForm();
        formRow.setRegistrationId(fixture.registrationId());
        formRow.setOriginalAttended(false);
        formRow.setOriginalParticipationConfirmed(false);
        formRow.setParticipationConfirmed(false);
        var form = new PaymentUpdateForm();
        form.setPayments(List.of(formRow));
        var controller = new PaymentManagementController(null, payments, null,
                mock(TournamentAccessService.class), null, null, attendanceWorkflow);

        service.confirmTelegram(fixture.requestId(), fixture.playerId(), fixture.start());
        var saved = new RedirectAttributesModelMap();
        controller.savePayments(fixture.tournamentId(), form, Owner.builder().id(99L).build(), saved);
        assertThat(saved.getFlashAttributes()).doesNotContainKey("errorMessage");
        entityManager.flush();
        entityManager.clear();
        assertState(fixture, "CONFIRMED", fixture.playerId());

        formRow.setOriginalParticipationConfirmed(true);
        var corrected = new RedirectAttributesModelMap();
        controller.savePayments(fixture.tournamentId(), form, Owner.builder().id(99L).build(), corrected);
        assertThat(corrected.getFlashAttributes()).doesNotContainKey("errorMessage");
        entityManager.flush();
        entityManager.clear();
        var registration = registrations.findById(fixture.registrationId()).orElseThrow();
        assertThat(registration.getParticipationConfirmed()).isFalse();
        assertThat(registration.getAttended()).isFalse();
        assertThat(requests.findById(fixture.requestId())).hasValueSatisfying(request ->
                assertThat(request.status()).isEqualTo(ParticipationStatus.CONFIRMED));
    }

    private Fixture fixture() {
        var player = player();
        var club = clubs.saveAndFlush(Club.builder().nombre("Учебный клуб").isActive(true).build());
        var event = tournaments.saveAndFlush(Tournament.builder().nombre("Учебный турнир").clubId(club.getId())
                .fechaInicio(LocalDate.now().plusDays(3)).horaInicio(LocalTime.NOON).tipo(TournamentType.CANCHA_ABIERTA)
                .modalidad(Modalidad.INDIVIDUAL).generoFormato(GenderFormat.MIXTO).categoriaNivel(Nivel.C8)
                .cupoMax(8).precio(BigDecimal.ZERO).moneda("ARS").estado(TournamentStatus.REGISTRO_ABIERTO)
                .contactoOrganizador("fixture@example.test").build());
        var row = registrations.saveAndFlush(TournamentRegistration.builder().tournament(event).player(player)
                .status(RegistrationStatus.CONFIRMED).isActive(true).position(1).build());
        var requestId = requests.open(row.getId(), null, Trigger.ORGANIZER, OffsetDateTime.now()).orElseThrow();
        entityManager.flush();
        return new Fixture(requestId, row.getId(), player.getId(), event.getId(), TournamentParticipationService.startsAt(event.getFechaInicio(), event.getHoraInicio(), event.getTimeZone()).getEpochSecond());
    }

    private PlayerPadel player() {
        var player = players.saveAndFlush(PlayerPadel.builder().nombre("Учебный").apellido("Игрок")
                .email(UUID.randomUUID() + "@example.test").passwordHash("fixture-hash").nivelJugador(Nivel.C8)
                .preferredLocale("ru").activo(true).emailConfirmado(true).build());
        player.setTelefono("+54911%08d".formatted(20_000_000 + player.getId()));
        return players.saveAndFlush(player);
    }

    private void assertState(Fixture fixture, String state, Long actorId) {
        assertThat(jdbc.queryForObject("SELECT participation_status FROM participation_requests_db WHERE id=?",
                String.class, fixture.requestId())).isEqualTo(state);
        assertThat(jdbc.queryForObject("SELECT responded_by FROM participation_requests_db WHERE id=?",
                Long.class, fixture.requestId())).isEqualTo(actorId);
        assertThat(jdbc.queryForObject("SELECT status FROM tournament_registrations_db WHERE id=?",
                String.class, fixture.registrationId())).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT participation_confirmed FROM tournament_registrations_db WHERE id=?",
                Boolean.class, fixture.registrationId())).isEqualTo("CONFIRMED".equals(state));
        assertThat(jdbc.queryForObject("SELECT attended FROM tournament_registrations_db WHERE id=?",
                Boolean.class, fixture.registrationId())).isFalse();
    }
}
