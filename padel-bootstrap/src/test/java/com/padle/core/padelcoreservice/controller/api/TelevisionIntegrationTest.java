package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.tournament.TournamentVisibility;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffOpponentSources;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.web.live.PublicLiveDtos;
import com.padle.core.web.live.Television;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {"spring.jpa.properties.hibernate.generate_statistics=true",
        "app.scheduling.enabled=false", "telegram.enabled=false", "telegram.players.enabled=false",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false"})
class TelevisionIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired TelevisionFixtures fixtures;
    @Autowired RoundRobinHelpFixtures accounts;
    @Autowired Television television;
    @Autowired TeamPlayoffService service;
    @Autowired TeamPlayoffOpponentSources sources;
    @Autowired TournamentConductHistory history;
    @Autowired TournamentRepository events;
    @Autowired AmericanoMatchRepository matches;
    @Autowired EntityManager em;

    @ParameterizedTest
    @ValueSource(ints = {12, 16})
    void snapshotPreservesBracketAndSavedResultsWithoutWriting(int count) throws Exception {
        var owner = accounts.owner(OwnerRole.SUPER_ADMIN, "TV-fixture-only!");
        var event = fixtures.playoff(owner, count);
        var expected = sources.read(event.getId());
        var first = matches.findByTournamentIdAndPlayoffStage(event.getId(), PlayoffStage.ROUND_OF_16).stream()
                .filter(match -> match.getCourtNumber() != null && !match.isCompleted()).findFirst().orElseThrow();
        service.submitPlayoffResult(first.getId(), 6, 4);
        var actual = television.snapshot(event.getId());
        assertThat(actual.live().ranking()).hasSize(count);
        assertThat(actual.bracket().matches()).hasSize(expected.matches().size());
        assertThat(actual.bracket().matches()).filteredOn(match -> match.matchId().equals(first.getId()))
                .allSatisfy(match -> {
                    assertThat(match.completed()).isTrue();
                    assertThat(match.firstGames()).isEqualTo(6);
                    assertThat(match.secondGames()).isEqualTo(4);
                });
        assertThat(actual.bracket().direct()).hasSize(count == 12 ? 4 : 0);
        assertThat(actual.pollSeconds()).isEqualTo(10);
        long version = history.revision(event.getId());
        em.flush(); em.clear();
        var stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        var response = mvc.perform(get(url(event.getId()))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.category").value("C6"))
                .andExpect(jsonPath("$.gender").value("MASCULINO")).andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("private-tv@example.test", "telefono", "email", "password", "hasPaid", "note");
        assertThat(stats.getEntityInsertCount() + stats.getEntityUpdateCount() + stats.getEntityDeleteCount()).isZero();
        assertThat(history.revision(event.getId())).isEqualTo(version);
    }

    @Test
    void liveCourtQueueAndRankingFollowConfirmedChanges() {
        var owner = accounts.owner(OwnerRole.SUPER_ADMIN, "TV-fixture-only!");
        var event = fixtures.qualification(owner, 12);
        var teams = service.getTeams(event.getId());
        var first = service.createQualificationMatch(event.getId(), teams.get(0).getId(), teams.get(1).getId(), 1);
        service.createQualificationMatch(event.getId(), teams.get(2).getId(), teams.get(3).getId(), 2);
        var queued = service.queueQualificationMatch(event.getId(), teams.get(4).getId(), teams.get(5).getId());
        var before = television.snapshot(event.getId());
        assertThat(before.live().queue()).hasSize(1);
        assertThat(before.live().queue().get(0).court()).isNull();
        assertThat(before.courts()).isEqualTo(5);
        var queuedMatch = matches.findById(queued.getId()).orElseThrow();
        queuedMatch.setPairingConfirmed(false);
        matches.saveAndFlush(queuedMatch);
        assertThat(television.snapshot(event.getId()).live().queue()).isEmpty();
        queuedMatch.setPairingConfirmed(true);
        matches.saveAndFlush(queuedMatch);
        assertThat(television.snapshot(event.getId()).live().queue()).hasSize(1);
        service.changeMatchCourt(first.getId(), 4);
        assertThat(television.snapshot(event.getId()).live().rounds()).flatExtracting(PublicLiveDtos.Round::matches)
                .filteredOn(match -> match.id().equals(first.getId())).allSatisfy(match -> assertThat(match.court()).isEqualTo(4));
        service.submitQualResult(first.getId(), 6, 3);
        var after = television.snapshot(event.getId());
        assertThat(after.live().rounds()).flatExtracting(PublicLiveDtos.Round::matches)
                .filteredOn(match -> match.id().equals(first.getId())).allSatisfy(match -> {
                    assertThat(match.completed()).isTrue();
                    assertThat(match.first().games()).isEqualTo(6);
                    assertThat(match.second().games()).isEqualTo(3);
                });
        assertThat(after.live().metadata().conductVersion()).isGreaterThan(before.live().metadata().conductVersion());
    }

    @Test
    void publicAccessAndErrorsMatchExistingLiveRules() throws Exception {
        var owner = accounts.owner(OwnerRole.SUPER_ADMIN, "TV-fixture-only!");
        var event = fixtures.empty(owner);
        event.setVisibilidad(TournamentVisibility.SOLO_POR_ENLACE);
        em.flush();
        mvc.perform(get(url(event.getId()))).andExpect(status().isOk())
                .andExpect(jsonPath("$.courts").value(0)).andExpect(jsonPath("$.live.ranking.length()").value(0L));
        for (String role : List.of("PLAYER", "CLUB_ADMIN", "ORGANIZER", "SUPER_ADMIN")) {
            mvc.perform(get(url(event.getId())).with(user("viewer").roles(role))).andExpect(status().isOk());
        }
        mvc.perform(get(viewUrl(event.getId())))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(view().name("tournaments/team-playoff/tv"))
                .andExpect(model().attributeExists("television"));
        mvc.perform(head(url(event.getId()))).andExpect(status().isOk());
        mvc.perform(post(url(event.getId())).with(user("admin").roles("SUPER_ADMIN")).with(csrf())).andExpect(status().isMethodNotAllowed());
        event.setEstado(TournamentStatus.BORRADOR); em.flush();
        mvc.perform(get(url(event.getId()))).andExpect(status().isNotFound());
        mvc.perform(get(viewUrl(event.getId()))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LIVE_EVENT_NOT_FOUND"));
        event.setEstado(TournamentStatus.CERRADO); event.setIsActive(false); em.flush();
        mvc.perform(get(url(event.getId()))).andExpect(status().isNotFound());
        event.setIsActive(true); event.setTipo(TournamentType.KING_OF_COURT); em.flush();
        mvc.perform(get(url(event.getId()))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LIVE_FORMAT_UNSUPPORTED"));
        mvc.perform(get("/tournaments/team-playoff/abc/tv"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("LIVE_INVALID_ID"));
        for (String invalid : List.of("0", "-1", "abc", "9223372036854775808")) {
            mvc.perform(get("/api/public/events/" + invalid + "/television"))
                    .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("LIVE_INVALID_ID"));
        }
    }

    private String url(long id) { return "/api/public/events/" + id + "/television"; }

    private String viewUrl(long id) {
        return "/tournaments/team-playoff/" + id + "/tv";
    }
}
