package com.padle.core.padelcoreservice.service;

import com.padle.core.application.ranking.ClassicMatchScore;
import com.padle.core.application.ranking.RankingService;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.padelcoreservice.dto.MatchDto;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.conduct.bracket.Match;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.ranking.Ranking;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.conduct.bracket.MatchStatus;
import com.padle.core.application.conduct.bracket.MatchType;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.conduct.bracket.MatchRepository;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.ranking.RankingRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * registrarVictoria/registrarDerrota/inicializarRanking не падают для игрока, у которого
 * ещё нет строки в ranking_db (обычный случай нового/малоактивного игрока, впервые
 * получающего результат матча).
 */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.mail.username=test@example.com",
        "spring.mail.password=test-password",
        "spring.security.oauth2.client.registration.google.client-id=test-client-id",
        "spring.security.oauth2.client.registration.google.client-secret=test-client-secret",
        "recaptcha.site-key=test-site-key",
        "recaptcha.secret-key=test-secret-key",
})
@Transactional
class RankingServiceTest {

    @Autowired
    private RankingService rankingService;
    @Autowired
    private MatchService matchService;
    @Autowired
    private RankingRepository rankingRepository;
    @Autowired
    private PlayerRepository playerRepository;
    @Autowired
    private MatchRepository matchRepository;
    @Autowired
    private TournamentRepository tournamentRepository;
    @Autowired
    private ClubRepository clubRepository;
    @Autowired
    private TournamentRegistrationRepository registrations;
    @Autowired
    private EntityManager entityManager;

    @Test
    void registrarVictoria_jugadorSinRankingPrevio_creaRankingConRachasEnCero() {
        PlayerPadel player = createPlayer();
        var score = new ClassicMatchScore(1, null, null, null, null, null, null);

        assertThatCode(() -> rankingService.registrarVictoria(player.getId(), score))
                .doesNotThrowAnyException();

        Ranking ranking = rankingRepository.findByPlayerId(player.getId()).orElseThrow();
        assertThat(ranking.getRachasActual()).isZero();
        assertThat(ranking.getRachasMaxima()).isZero();
        assertThat(ranking.getPartidosGanados()).isEqualTo(1);
    }

    @Test
    void registrarDerrota_jugadorSinRankingPrevio_creaRankingConRachasEnCero() {
        PlayerPadel player = createPlayer();
        var score = new ClassicMatchScore(1, null, null, null, null, null, null);

        assertThatCode(() -> rankingService.registrarDerrota(player.getId(), score))
                .doesNotThrowAnyException();

        Ranking ranking = rankingRepository.findByPlayerId(player.getId()).orElseThrow();
        assertThat(ranking.getRachasActual()).isZero();
        assertThat(ranking.getRachasMaxima()).isZero();
        assertThat(ranking.getPartidosPerdidos()).isEqualTo(1);
    }

    @Test
    void inicializarRanking_jugadorSinRankingPrevio_creaRankingConRachasEnCero() {
        PlayerPadel player = createPlayer();

        var dto = rankingService.inicializarRanking(player.getId());

        assertThat(dto).isNotNull();
        Ranking ranking = rankingRepository.findByPlayerId(player.getId()).orElseThrow();
        assertThat(ranking.getRachasActual()).isZero();
        assertThat(ranking.getRachasMaxima()).isZero();
    }

    @Test
    void updateMatchResult_jugadoresSinRankingPrevio_flujoCompletoNoFalla() {
        PlayerPadel winner = createPlayer();
        PlayerPadel loser = createPlayer();
        Match match = createMatch(winner.getId(), loser.getId());
        match.setCancha("Cancha 3");
        match.setArbitro("Test Referee");

        MatchDto resultDto = MatchDto.builder()
                .set1Equipo1(6)
                .set1Equipo2(2)
                .set2Equipo1(6)
                .set2Equipo2(3)
                .build();

        MatchDto updated = matchService.updateMatchResult(match.getTournamentId(), match.getId(), resultDto);
        assertThat(updated.getResultadoString()).isEqualTo("6-2, 6-3");
        entityManager.flush();
        entityManager.clear();

        Match persisted = matchRepository.findById(match.getId()).orElseThrow();
        assertThat(persisted.getEstado()).isEqualTo(MatchStatus.FINALIZADO);
        assertThat(persisted.getGanadorId()).isEqualTo(winner.getId());
        assertThat(persisted.getPerdedorId()).isEqualTo(loser.getId());
        assertThat(persisted.getPuntosEquipo1()).isEqualTo(12);
        assertThat(persisted.getPuntosEquipo2()).isEqualTo(5);
        assertThat(persisted.getCancha()).isEqualTo("Cancha 3");
        assertThat(persisted.getArbitro()).isEqualTo("Test Referee");

        Ranking winnerRanking = rankingRepository.findByPlayerId(winner.getId()).orElseThrow();
        Ranking loserRanking = rankingRepository.findByPlayerId(loser.getId()).orElseThrow();
        assertThat(winnerRanking.getRachasActual()).isZero();
        assertThat(winnerRanking.getRachasMaxima()).isZero();
        assertThat(winnerRanking.getPartidosGanados()).isEqualTo(1);
        assertThat(loserRanking.getRachasActual()).isZero();
        assertThat(loserRanking.getRachasMaxima()).isZero();
        assertThat(loserRanking.getPartidosPerdidos()).isEqualTo(1);
    }

    @Test
    void recalculationCountsOnlyParticipatedRegistrationsAfterInitialization() {
        PlayerPadel player = createPlayer();
        for (RegistrationStatus status : List.of(RegistrationStatus.PARTICIPATED, RegistrationStatus.CONFIRMED)) {
            registrations.save(TournamentRegistration.builder().player(player).tournament(createTournament())
                    .status(status).build());
        }

        rankingService.actualizarRankingJugador(player.getId());
        Ranking row = rankingRepository.findByPlayerId(player.getId()).orElseThrow();
        assertThat(row.getPuntos()).isEqualTo(1000);
        row.setPartidosGanados(4);
        row.setRachasActual(3);
        row.setTorneosGanados(1);

        rankingService.actualizarRankingJugador(player.getId());
        entityManager.flush();
        entityManager.clear();

        Ranking updated = rankingRepository.findByPlayerId(player.getId()).orElseThrow();
        assertThat(updated.getTorneosJugados()).isOne();
        assertThat(updated.getTorneosGanados()).isZero();
        assertThat(updated.getPuntos()).isEqualTo(1050);
        assertThat(updated.getPartidosGanados()).isEqualTo(4);
        assertThat(updated.getRachasActual()).isEqualTo(3);
    }

    @Test
    void fullRankingUpdatesBestPositionInsideWriteTransaction() {
        PlayerPadel player = createPlayer();
        rankingService.inicializarRanking(player.getId());
        Ranking row = rankingRepository.findByPlayerId(player.getId()).orElseThrow();
        row.setPuntos(Integer.MAX_VALUE);
        row.setPosicionActual(12);
        rankingRepository.flush();
        assertThat(row.getMejorPosicion()).isEqualTo(12);

        var top = rankingService.getTopRanking(1);
        assertThat(top).hasSize(1);
        assertThat(top.get(0).posicionActual()).isEqualTo(12);
        var leader = rankingService.getRankingCompleto().get(0);
        assertThat(leader.id()).isEqualTo(row.getId());
        assertThat(leader.posicionActual()).isOne();
        assertThat(leader.posicionAnterior()).isEqualTo(12);
        assertThat(leader.getTendencia()).isEqualTo("ASCENDENTE");
        entityManager.flush();
        entityManager.clear();
        assertThat(rankingRepository.findByPlayerId(player.getId()).orElseThrow().getMejorPosicion()).isOne();
    }

    private PlayerPadel createPlayer() {
        String suffix = "LFPT398-" + UUID.randomUUID();
        return playerRepository.save(PlayerPadel.builder()
                .nombre("Test")
                .apellido("Player")
                .email(suffix + "@example.com")
                .passwordHash("$2b$12$test")
                .activo(true)
                .emailConfirmado(true)
                .oauth2User(false)
                .preferredLocale("es")
                .nivelJugador(Nivel.C9)
                .build());
    }

    private Match createMatch(Long player1Id, Long player2Id) {
        return matchRepository.save(Match.builder()
                .tournamentId(createTournament().getId())
                .ronda(1)
                .partidoNumero(1)
                .tipo(MatchType.INDIVIDUAL)
                .player1Id(player1Id)
                .player2Id(player2Id)
                .build());
    }

    private Tournament createTournament() {
        Club club = clubRepository.save(Club.builder()
                .nombre("Club " + UUID.randomUUID())
                .isActive(true)
                .build());
        return tournamentRepository.save(Tournament.builder()
                .clubId(club.getId())
                .nombre("Torneo " + UUID.randomUUID())
                .fechaInicio(LocalDate.now().plusDays(7))
                .horaInicio(LocalTime.of(10, 0))
                .generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.C7)
                .tipo(TournamentType.CANCHA_ABIERTA)
                .modalidad(Modalidad.INDIVIDUAL)
                .cupoMax(8)
                .precio(BigDecimal.ZERO)
                .estado(TournamentStatus.REGISTRO_ABIERTO)
                .contactoOrganizador("test@example.com")
                .isActive(true)
                .build());
    }
}
