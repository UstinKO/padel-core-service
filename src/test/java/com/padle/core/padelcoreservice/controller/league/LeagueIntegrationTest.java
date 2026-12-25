package com.padle.core.padelcoreservice.controller.league;

import com.padle.core.application.league.LeagueStore.Score;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Correction;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Publication;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Response;
import com.padle.core.application.league.LeagueStore.Decision;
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

    private PlayerPadel account() {
        return accounts.saveAndFlush(PlayerPadel.builder().nombre("League").apellido("Fixture")
                .email(UUID.randomUUID() + "@example.test").passwordHash("fixture")
                .activo(true).emailConfirmado(true).preferredLocale("es").nivelJugador(Nivel.C7).build());
    }
}
