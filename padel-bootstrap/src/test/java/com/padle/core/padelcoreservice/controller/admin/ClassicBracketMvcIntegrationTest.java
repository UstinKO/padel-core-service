package com.padle.core.padelcoreservice.controller.admin;

import com.padle.core.application.conduct.bracket.MatchStatus;
import com.padle.core.application.ranking.RankingService;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.support.OwnerFixtures;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.conduct.bracket.Match;
import com.padle.core.persistence.conduct.bracket.MatchRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.ranking.RankingRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.mail.username=test@example.com",
        "spring.mail.password=test-password",
        "spring.security.oauth2.client.registration.google.client-id=test-client-id",
        "spring.security.oauth2.client.registration.google.client-secret=test-client-secret",
        "recaptcha.site-key=test-site-key",
        "recaptcha.secret-key=test-secret-key",
})
class ClassicBracketMvcIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ClubRepository clubs;
    @Autowired private TournamentRepository tournaments;
    @Autowired private MatchRepository matches;
    @Autowired private PlayerRepository players;
    @Autowired private RankingRepository rankings;
    @Autowired private OwnerFixtures owners;
    @MockitoSpyBean private RankingService rankingService;

    private final List<Fixture> fixtures = new ArrayList<>();

    @AfterEach
    void deleteFixtures() {
        for (Fixture fixture : fixtures) {
            matches.deleteAll(matches.findByTournamentId(fixture.tournamentId()));
            fixture.playerIds().forEach(id -> rankings.findByPlayerId(id).ifPresent(rankings::delete));
            players.deleteAllById(fixture.playerIds());
            tournaments.deleteById(fixture.tournamentId());
            owners.deleteById(fixture.owner().getId());
            clubs.deleteById(fixture.owner().getClubId());
        }
    }

    @Test
    void keepsFormResponsesAndRejectsMatchFromAnotherTournament() throws Exception {
        Fixture own = generateBracket();
        Fixture other = generateBracket();
        mvc.perform(get(path(own.tournamentId())).with(user(own.owner())))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/tournaments/matches"));
        assertThat(own.first().getPlayer1Id()).isEqualTo(own.playerIds().get(0));
        assertThat(own.second().getPlayer1Id()).isEqualTo(own.playerIds().get(2));
        assertThat(own.last().getPlayer1Id()).isNull();

        submitScore(own.tournamentId(), own.first(), other.owner(), 6, 2)
                .andExpect(redirectedUrl("/error/403"));
        submitScore(own.tournamentId(), other.first(), own.owner(), 6, 2)
                .andExpect(redirectedUrl(path(own.tournamentId())))
                .andExpect(flash().attributeExists("errorMessage"));
        assertThat(load(other.first()).getEstado()).isEqualTo(MatchStatus.PROGRAMADO);

        submitScore(own.tournamentId(), own.first(), own.owner(), 6, 2)
                .andExpect(redirectedUrl(path(own.tournamentId())))
                .andExpect(flash().attributeExists("successMessage"));
        submitScore(own.tournamentId(), own.second(), own.owner(), 6, 1)
                .andExpect(flash().attributeExists("successMessage"));
        assertThat(load(own.last()).getPlayer1Id()).isEqualTo(own.playerIds().get(0));
        assertThat(load(own.last()).getPlayer2Id()).isEqualTo(own.playerIds().get(2));

        submitScore(own.tournamentId(), load(own.last()), own.owner(), 6, 4)
                .andExpect(flash().attributeExists("successMessage"));
        submitScore(own.tournamentId(), load(own.last()), own.owner(), 6, 5)
                .andExpect(flash().attributeExists("successMessage"));
        assertThat(load(own.last()).getEstado()).isEqualTo(MatchStatus.FINALIZADO);
        assertThat(load(own.last()).getSet1Equipo2()).isEqualTo(5);
        assertThat(load(own.last()).getGanadorId()).isEqualTo(own.playerIds().get(0));
    }

    @Test
    void rollsBackTheMatchAndRankingsAndDoesNotAdvanceWhenTheRankingWriteFails() throws Exception {
        Fixture own = generateBracket();
        Long winner = own.playerIds().get(0);
        Long loser = own.playerIds().get(1);
        doThrow(new IllegalStateException("Ошибка записи рейтинга"))
                .when(rankingService).registrarDerrota(eq(loser), any());

        submitScore(own.tournamentId(), own.first(), own.owner(), 6, 2)
                .andExpect(redirectedUrl(path(own.tournamentId())))
                .andExpect(flash().attributeExists("errorMessage"));

        Match persisted = load(own.first());
        assertThat(persisted.getEstado()).isEqualTo(MatchStatus.PROGRAMADO);
        assertThat(persisted.getSet1Equipo1()).isNull();
        assertThat(persisted.getGanadorId()).isNull();
        assertThat(rankings.findByPlayerId(winner)).isEmpty();
        assertThat(rankings.findByPlayerId(loser)).isEmpty();
        assertThat(load(own.last()).getPlayer1Id()).isNull();
    }

    private ResultActions submitScore(Long tournamentId, Match match, Owner actor, int first, int second) throws Exception {
        return mvc.perform(post(path(tournamentId) + "/" + match.getId()).with(user(actor)).with(csrf())
                .param("set1Equipo1", Integer.toString(first))
                .param("set1Equipo2", Integer.toString(second))
                .param("ganadorId", match.getPlayer1Id().toString()));
    }

    private Fixture generateBracket() throws Exception {
        Club club = clubs.save(Club.builder().nombre("Club " + UUID.randomUUID()).isActive(true).build());
        Owner owner = owners.save(Owner.builder().email(UUID.randomUUID() + "@example.test")
                .password("irrelevant-hash").firstName("Test").lastName("Owner")
                .clubId(club.getId()).role(OwnerRole.CLUB_ADMIN).build());
        Tournament event = tournaments.save(Tournament.builder()
                .clubId(club.getId()).ownerId(owner.getId()).nombre("Torneo " + UUID.randomUUID())
                .fechaInicio(LocalDate.now().plusDays(7)).horaInicio(LocalTime.NOON)
                .generoFormato(GenderFormat.MIXTO).categoriaNivel(Nivel.C7)
                .tipo(TournamentType.CANCHA_ABIERTA).modalidad(Modalidad.INDIVIDUAL)
                .cupoMax(8).precio(BigDecimal.ZERO).estado(TournamentStatus.REGISTRO_ABIERTO)
                .contactoOrganizador("test@example.test").isActive(true).build());
        List<Long> playerIds = IntStream.range(0, 4).mapToObj(index -> players.save(PlayerPadel.builder()
                .nombre("Test").apellido("Player " + index).email(UUID.randomUUID() + "@example.test")
                .passwordHash("irrelevant-hash").activo(true).emailConfirmado(true)
                .preferredLocale("es").nivelJugador(Nivel.C7).build()).getId()).toList();

        mvc.perform(post(path(event.getId()) + "/generate").with(user(owner)).with(csrf())
                .param("playerIds", playerIds.stream().map(String::valueOf).toArray(String[]::new)))
                .andExpect(redirectedUrl(path(event.getId())))
                .andExpect(flash().attributeExists("successMessage"));
        assertThat(matches.findByTournamentId(event.getId())).hasSize(3);
        Fixture fixture = new Fixture(owner, event.getId(), playerIds, matchAt(event.getId(), 1, 1),
                matchAt(event.getId(), 1, 2), matchAt(event.getId(), 2, 1));
        fixtures.add(fixture);
        return fixture;
    }

    private Match matchAt(Long tournamentId, int round, int slot) {
        return matches.findByTournamentIdAndRondaAndPartidoNumero(tournamentId, round, slot).orElseThrow();
    }

    private Match load(Match match) {
        return matches.findById(match.getId()).orElseThrow();
    }

    private static String path(Long tournamentId) {
        return "/admin/tournaments/" + tournamentId + "/matches";
    }

    private record Fixture(Owner owner, Long tournamentId, List<Long> playerIds, Match first, Match second, Match last) {
    }
}
