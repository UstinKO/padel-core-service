package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"telegram.enabled=false", "telegram.players.enabled=false", "app.scheduling.enabled=false"})
@Transactional
class TournamentParticipationTelegramIntegrationTest {
    @Autowired TournamentParticipationService service;
    @Autowired ParticipationRequestStore requests;
    @Autowired PlayerRepository players;
    @Autowired ClubRepository clubs;
    @Autowired TournamentRepository tournaments;
    @Autowired TournamentRegistrationRepository registrations;
    @Autowired EntityManager entityManager;
    @Autowired JdbcTemplate jdbc;

    private record Fixture(UUID requestId, long registrationId, long playerId, long start) {}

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
        return new Fixture(requestId, row.getId(), player.getId(), TournamentParticipationService.startsAt(event.getFechaInicio(), event.getHoraInicio(), event.getTimeZone()).getEpochSecond());
    }

    private PlayerPadel player() {
        return players.saveAndFlush(PlayerPadel.builder().nombre("Учебный").apellido("Игрок")
                .email(UUID.randomUUID() + "@example.test").passwordHash("fixture-hash").nivelJugador(Nivel.C8)
                .preferredLocale("ru").activo(true).emailConfirmado(true).build());
    }

    private void assertState(Fixture fixture, String state, Long actorId) {
        assertThat(jdbc.queryForObject("SELECT participation_status FROM participation_requests_db WHERE id=?",
                String.class, fixture.requestId())).isEqualTo(state);
        assertThat(jdbc.queryForObject("SELECT responded_by FROM participation_requests_db WHERE id=?",
                Long.class, fixture.requestId())).isEqualTo(actorId);
        assertThat(jdbc.queryForObject("SELECT status FROM tournament_registrations_db WHERE id=?",
                String.class, fixture.registrationId())).isEqualTo("CONFIRMED");
    }
}
