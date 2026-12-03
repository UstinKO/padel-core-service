package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.tournament.*;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffAddTeamRequest;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.padelcoreservice.service.TournamentNotificationService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.scheduling.enabled=false", "recaptcha.enabled=false",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test", "recaptcha.site-key=test", "recaptcha.secret-key=test",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "disposable-email-domains.checkers.daily-updated-domains=false", "disposable-email-domains.checkers.reload.enabled=false"})
@AutoConfigureMockMvc
@Transactional
class PlayoffOpponentIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired RoundRobinHelpFixtures accounts;
    @Autowired TeamPlayoffService service;
    @Autowired TournamentRepository events;
    @Autowired PlayerRepository players;
    @Autowired AmericanoMatchRepository matches;
    @Autowired EntityManager entities;
    @MockitoBean EmailService email;
    @MockitoBean TournamentNotificationService notifications;

    @Test void twelvePairsProduceSamePublicAndAdminProjectionWithoutSavingAnything() throws Exception {
        var owner = accounts.owner(OwnerRole.CLUB_ADMIN, "Isolated-opponent-QA!");
        var event = seed(owner);
        entities.flush(); entities.clear();
        var before = matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(event.getId()).stream()
                .map(m -> m.getId() + ":" + m.getTeam1Id() + ":" + m.getTeam2Id() + ":" + m.getStatus()
                        + ":" + m.getNextMatchId() + ":" + m.getNextMatchSlot() + ":" + m.getStartedAt()).toList();
        var statistics = entities.getEntityManagerFactory().unwrap(org.hibernate.SessionFactory.class).getStatistics();
        statistics.clear();
        var publicResult = mvc.perform(get(publicUrl(event))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.waiting.length()").value(4L))
                .andExpect(jsonPath("$.waiting[0].state").value("PRELIMINARY"))
                .andReturn().getResponse().getContentAsString();
        var adminResult = mvc.perform(get(adminUrl(event)).with(user(owner))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(adminResult).isEqualTo(publicResult);
        assertThat(statistics.getEntityInsertCount() + statistics.getEntityUpdateCount() + statistics.getEntityDeleteCount()).isZero();
        assertThat(publicResult).doesNotContain("WaitingSeconds", "phone", "email", "pairingOverrideReason");
        entities.flush(); entities.clear();
        assertThat(matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(event.getId()).stream()
                .map(m -> m.getId() + ":" + m.getTeam1Id() + ":" + m.getTeam2Id() + ":" + m.getStatus()
                        + ":" + m.getNextMatchId() + ":" + m.getNextMatchSlot() + ":" + m.getStartedAt()).toList()).isEqualTo(before);
        var stranger = accounts.owner(OwnerRole.ORGANIZER, "Isolated-opponent-QA!");
        mvc.perform(get(adminUrl(event)).with(user(stranger))).andExpect(status().isForbidden());
        mvc.perform(get(adminUrl(event))).andExpect(status().isUnauthorized());
    }

    @Test void draftAndInactiveEventsAreNotExposedPublicly() throws Exception {
        var event = seed(accounts.owner(OwnerRole.SUPER_ADMIN, "Isolated-opponent-QA!"));
        event.setEstado(TournamentStatus.BORRADOR);
        events.saveAndFlush(event);
        mvc.perform(get(publicUrl(event))).andExpect(status().isNotFound());
        event.setEstado(TournamentStatus.CERRADO);
        event.setIsActive(false);
        events.saveAndFlush(event);
        mvc.perform(get(publicUrl(event))).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/events/0/playoff-opponents")).andExpect(status().isUnprocessableEntity());
    }

    Tournament seed(Owner owner) {
        var event = events.saveAndFlush(Tournament.builder().nombre("Opponent QA — 12 parejas")
                .clubId(owner.getClubIds().iterator().next()).ownerId(owner.getId()).tipo(TournamentType.AMERICANO_TEAMS)
                .modalidad(Modalidad.DOBLES).generoFormato(GenderFormat.MIXTO).categoriaNivel(Nivel.C7)
                .cupoMax(24).precio(BigDecimal.ZERO).moneda("ARS").isActive(true).estado(TournamentStatus.CERRADO)
                .fechaInicio(LocalDate.now()).horaInicio(LocalTime.of(10, 0)).timeZone("America/Argentina/Buenos_Aires")
                .contactoOrganizador("+12025550999").build());
        var teams = IntStream.rangeClosed(1, 12).mapToObj(number -> {
            var request = new TeamPlayoffAddTeamRequest();
            request.setPlayer1Id(player(number, "A").getId());
            request.setPlayer2Id(player(number, "B").getId());
            request.setHasPaid(true); request.setAttended(true); request.setRegistrationSource("ADMIN_MANUAL");
            return service.addTeam(event.getId(), request).getId();
        }).toList();
        service.initQualification(event.getId(), 5);
        int[][] pairs = {{0,1},{2,3},{4,5},{6,7},{8,9},{10,11},{1,3},{5,7},{0,2},{4,6},{8,10},{9,11}};
        for (int[] pair : pairs) {
            var match = service.createQualificationMatch(event.getId(), teams.get(pair[0]), teams.get(pair[1]), 1);
            service.submitQualResult(match.getId(), 6, 4);
        }
        service.initPlayoff(event.getId());
        return event;
    }

    private PlayerPadel player(int number, String side) {
        return players.saveAndFlush(PlayerPadel.builder().nombre("QA Pair " + number).apellido(side)
                .email(UUID.randomUUID() + "@example.test").passwordHash("!isolated-no-login")
                .activo(true).emailConfirmado(true).preferredLocale("ru").nivelJugador(Nivel.C7).build());
    }

    private static String publicUrl(Tournament event) { return "/api/public/events/" + event.getId() + "/playoff-opponents"; }
    private static String adminUrl(Tournament event) { return "/api/admin/tournaments/" + event.getId() + "/playoff-opponents"; }
}
