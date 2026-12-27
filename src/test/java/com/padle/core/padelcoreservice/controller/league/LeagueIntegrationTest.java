package com.padle.core.padelcoreservice.controller.league;

import com.padle.core.application.identity.PlayerDirectory;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.league.LeagueStore;
import com.padle.core.application.league.LeagueStore.Score;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Actor;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Cancellation;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Correction;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Publication;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Rejected;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Response;
import com.padle.core.application.league.LeagueStore.Decision;
import com.padle.core.padelcoreservice.league.LeagueTelegramAnnouncements;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

import static com.padle.core.padelcoreservice.support.PlayerFixtures.playerUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"recaptcha.enabled=false", "app.auth.google-enabled=false"})
@AutoConfigureMockMvc
@Transactional
class LeagueIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlayerRepository accounts;
    @Autowired ObjectMapper json;
    @Autowired LeagueStore store;
    @Autowired LeagueTelegramAnnouncements announcements;
    @Autowired PlayerDirectory directory;
    @Autowired PlayerProfiles profiles;

    @Test
    void publicationReviewAndCorrectionAcrossDivisions() throws Exception {
        var author = account();
        var partner = account();
        var observer = account();
        jdbc.update("INSERT INTO community_league_snapshot VALUES (true, now() - interval '1 day', 'test')");
        jdbc.update("""
                INSERT INTO community_league_player (ref, label, league, baseline, archived, account_id)
                VALUES ('D1', 'A', 1, 500, false, ?), ('D2', 'B', 2, 500, false, ?),
                       ('D3', 'C', 3, 500, false, null), ('D4', 'D', 3, 500, false, null)
                """, author.getId(), partner.getId());
        var four = List.of("D1", "D2", "D3", "D4");
        var firstDay = UUID.randomUUID();
        var firstGame = firstDay + "-1";
        var first = new Publication(firstDay, null, List.of(new Score(four, 6, 2)));

        mvc.perform(post("/api/league/days").with(playerUser(observer)).with(csrf())
                        .contentType(APPLICATION_JSON).content(json.writeValueAsString(first)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/league/days").with(playerUser(author))
                        .contentType(APPLICATION_JSON).content(json.writeValueAsString(first)))
                .andExpect(status().isForbidden());
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/league/days").with(playerUser(author)).with(csrf())
                            .contentType(APPLICATION_JSON).content(json.writeValueAsString(first)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].closing[0]").value(515));
        }

        mvc.perform(get("/api/league").with(playerUser(observer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canEnterScores").value(false))
                .andExpect(jsonPath("$.players[0].rating").value(515))
                .andExpect(jsonPath("$.history[0].score.a").value(6))
                .andExpect(jsonPath("$.history[0].canReport").value(false));
        mvc.perform(post("/api/league/games/{id}/review", firstGame).with(playerUser(observer)).with(csrf())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(new Response(1, Decision.REPORTED, "Счёт записан наоборот"))))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/league/games/{id}/review", firstGame).with(playerUser(partner)).with(csrf())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(new Response(1, Decision.CONFIRMED, ""))))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/league/games/{id}/review", firstGame).with(playerUser(partner)).with(csrf())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(new Response(1, Decision.REPORTED, "Счёт записан наоборот"))))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/league").with(playerUser(author)))
                .andExpect(jsonPath("$.canEnterScores").value(true))
                .andExpect(jsonPath("$.players[0].rating").value(515))
                .andExpect(jsonPath("$.history[0].status").value("reported"))
                .andExpect(jsonPath("$.history[0].reviews[0]").doesNotExist());

        var secondDay = UUID.randomUUID();
        var second = new Publication(secondDay, null, List.of(new Score(four, 6, 2)));
        mvc.perform(post("/api/league/days").with(playerUser(partner)).with(csrf())
                        .contentType(APPLICATION_JSON).content(json.writeValueAsString(second)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].opening[0]").value(515));

        mvc.perform(post("/api/league/games/{id}/correction", firstGame)
                        .with(user("moderator").roles("SUPER_ADMIN")).with(csrf())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(new Correction(1, 2, 6, false, "Сверка записи"))))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/league").with(playerUser(author)))
                .andExpect(jsonPath("$.history[0].opening[0]").value(485))
                .andExpect(jsonPath("$.history[1].version").value(2))
                .andExpect(jsonPath("$.history[1].status").value("published"));
        mvc.perform(post("/api/league/games/{id}/review", firstGame).with(playerUser(partner)).with(csrf())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(new Response(1, Decision.CONFIRMED, ""))))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_league_game", Integer.class)).isEqualTo(2);
    }

    @Test
    void leagueAdministratorCanPublishAndVoidButCannotEditScores() throws Exception {
        var delegate = account();
        var spectator = account();
        var admin = user("moderator").roles("SUPER_ADMIN");
        jdbc.update("INSERT INTO community_league_snapshot VALUES (true, now() - interval '1 day', 'test')");
        jdbc.update("""
                INSERT INTO community_league_player (ref, label, league, baseline, archived)
                VALUES ('D1', 'A', 1, 500, false), ('D2', 'B', 2, 500, false),
                       ('D3', 'C', 3, 500, false), ('D4', 'D', 3, 500, false)
                """);
        String grant = "{\"enabled\":true}";
        var score = new Score(List.of("D1", "D2", "D3", "D4"), 6, 2);
        var day = UUID.randomUUID();

        mvc.perform(get("/api/league/scorekeepers").with(playerUser(delegate))).andExpect(status().isForbidden());
        mvc.perform(post("/api/league/scorekeepers/{id}", delegate.getId()).with(playerUser(delegate)).with(csrf())
                        .contentType(APPLICATION_JSON).content(grant)).andExpect(status().isForbidden());
        mvc.perform(get("/api/league/scorekeepers/search").with(admin).param("query", delegate.getEmail()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(delegate.getId()));
        mvc.perform(post("/api/league/scorekeepers/{id}", delegate.getId()).with(admin).with(csrf())
                        .contentType(APPLICATION_JSON).content(grant)).andExpect(status().isNoContent());
        mvc.perform(get("/api/league/scorekeepers").with(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].email").value(delegate.getEmail()));
        mvc.perform(get("/api/league").with(playerUser(delegate)))
                .andExpect(jsonPath("$.admin").value(false))
                .andExpect(jsonPath("$.canPublishForOthers").value(true))
                .andExpect(jsonPath("$.canEnterScores").value(true));

        mvc.perform(post("/api/league/days").with(playerUser(delegate)).with(csrf())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(new Publication(day, null, List.of(score)))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].closing[0]").value(515));
        mvc.perform(post("/api/league/games/{id}/correction", day + "-1").with(playerUser(delegate)).with(csrf())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(new Correction(1, 2, 6, false, "Корректировка"))))
                .andExpect(status().isForbidden());

        var nextDay = UUID.randomUUID();
        mvc.perform(post("/api/league/days").with(playerUser(delegate)).with(csrf())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(new Publication(nextDay, null, List.of(score)))))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].opening[0]").value(515))
                .andExpect(jsonPath("$[0].canVoid").value(true));
        String cancellation = "{\"version\":1,\"reason\":\"Тестовый результат\"}";
        mvc.perform(post("/api/league/games/{id}/void", day + "-1").with(playerUser(spectator)).with(csrf())
                        .contentType(APPLICATION_JSON).content(cancellation))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/league/games/{id}/void", day + "-1").with(playerUser(delegate)).with(csrf())
                        .contentType(APPLICATION_JSON).content("{\"version\":1,\"reason\":\" \"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("reason"));
        mvc.perform(post("/api/league/games/{id}/void", day + "-1").with(playerUser(delegate)).with(csrf())
                        .contentType(APPLICATION_JSON).content(cancellation))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/league").with(playerUser(delegate)))
                .andExpect(jsonPath("$.players[0].rating").value(515))
                .andExpect(jsonPath("$.history[0].opening[0]").value(500))
                .andExpect(jsonPath("$.history[1].status").value("voided"))
                .andExpect(jsonPath("$.history[1].canVoid").value(false));
        assertThat(jdbc.queryForObject("SELECT reason FROM community_league_correction", String.class))
                .isEqualTo("Тестовый результат");

        mvc.perform(post("/api/league/scorekeepers/{id}", delegate.getId()).with(admin).with(csrf())
                        .contentType(APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/league").with(playerUser(delegate)))
                .andExpect(jsonPath("$.canPublishForOthers").value(false))
                .andExpect(jsonPath("$.canEnterScores").value(false))
                .andExpect(jsonPath("$.history[0].canVoid").value(false));
        mvc.perform(post("/api/league/games/{id}/void", nextDay + "-1").with(playerUser(delegate)).with(csrf())
                        .contentType(APPLICATION_JSON).content(cancellation))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/league/days").with(playerUser(delegate)).with(csrf())
                        .contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(new Publication(UUID.randomUUID(), null, List.of(score)))))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_league_game", Integer.class)).isEqualTo(2);
    }

    @Test
    void singleAccountCanPublishAndCancelWhileMembersAndOtherAdminsCanRead() {
        var owner = new Actor(account().getId(), "owner", false);
        var member = new Actor(account().getId(), "member", false);
        var otherAdmin = new Actor(account().getId(), "other-admin", true);
        var spectator = new Actor(null, "telegram", false);
        var league = new LeagueService(store, announcements, directory, profiles, owner.id());
        jdbc.update("INSERT INTO community_league_snapshot VALUES (true, now() - interval '1 day', 'test')");
        jdbc.update("""
                INSERT INTO community_league_player (ref, label, league, baseline, archived, account_id)
                VALUES ('D1', 'A', 1, 500, false, ?), ('D2', 'B', 1, 500, false, null),
                       ('D3', 'C', 1, 500, false, null), ('D4', 'D', 1, 500, false, null)
                """, member.id());
        store.grantScorekeeper(member.id(), "fixture");
        var score = new Score(List.of("D1", "D2", "D3", "D4"), 6, 2);
        var publication = new Publication(UUID.randomUUID(), null, List.of(score));

        assertThat(league.view(owner, 0, null, null).canPublishForOthers()).isTrue();
        String game = league.publish(owner, publication).get(0).id();
        for (var viewer : List.of(member, otherAdmin, spectator)) {
            var view = league.view(viewer, 0, null, null);
            assertThat(view.canEnterScores()).isFalse();
            assertThat(view.players().get(0).rating()).isEqualTo(515);
            assertThat(view.history().get(0).score()).isEqualTo(score);
            assertThat(view.history().get(0).canVoid()).isFalse();
            assertThat(view.history().get(0).canCorrect()).isFalse();
            assertThatThrownBy(() -> league.publish(viewer, new Publication(UUID.randomUUID(), null, List.of(score))))
                    .isInstanceOf(Rejected.class).hasMessage("forbidden");
            assertThatThrownBy(() -> league.voidResult(viewer, game, new Cancellation(1, "Проверка")))
                    .isInstanceOf(Rejected.class).hasMessage("forbidden");
        }
        assertThatThrownBy(() -> league.correct(otherAdmin, game, new Correction(1, 2, 6, false, "Проверка")))
                .isInstanceOf(Rejected.class).hasMessage("forbidden");
        league.voidResult(owner, game, new Cancellation(1, "Тест"));
        assertThat(league.view(spectator, 0, null, null).players().get(0).rating()).isEqualTo(500);
    }

    private PlayerPadel account() {
        return accounts.saveAndFlush(PlayerPadel.builder().nombre("League").apellido("Fixture")
                .email(UUID.randomUUID() + "@example.test").passwordHash("fixture")
                .activo(true).emailConfirmado(true).preferredLocale("es").nivelJugador(Nivel.C7).build());
    }
}
