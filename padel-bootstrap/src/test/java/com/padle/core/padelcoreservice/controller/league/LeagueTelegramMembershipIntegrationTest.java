package com.padle.core.padelcoreservice.controller.league;

import com.padle.core.application.league.LeagueStore.Score;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.league.LeagueService;
import com.padle.core.application.league.LeagueService.Publication;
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

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.padle.core.padelcoreservice.controller.league.LeagueTelegramIntegrationTest.signedLaunch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "recaptcha.enabled=false", "app.auth.google-enabled=false", "telegram.players.enabled=false",
        "telegram.players.bot-token=league-test-fixture", "app.league.telegram.enabled=true",
        "app.league.player-self-service-enabled=true", "app.league.score-entry-account-id=900000"
})
@AutoConfigureMockMvc
@Transactional
class LeagueTelegramMembershipIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlayerRepository accounts;
    @Autowired ObjectMapper json;

    @Test
    void linksOnlyOneVerifiedAndUnclaimedRowAndEnforcesOwnMatchesInPilot() throws Exception {
        var player = connectedAccount(10101);
        var outsider = connectedAccount(20202);
        var owner = connectedAccount(30303);
        jdbc.update("INSERT INTO community_league_snapshot VALUES (true, now() - interval '1 day', 'self-service')");
        jdbc.update("""
                INSERT INTO community_league_player (ref, label, league, baseline, archived, account_id)
                VALUES ('D1', '@pair_player', 1, 500, false, null), ('D2', '@other_one', 1, 500, false, null),
                       ('D3', '@other_two', 1, 500, false, null), ('D4', '@duplicate', 2, 500, false, null),
                       ('D5', '@Duplicate', 1, 500, false, null), ('D6', '@archived', 1, 500, true, null),
                       ('D7', '@reserved', 1, 500, false, ?), ('D8', '@new_handle', 1, 500, false, null),
                       ('S1', '@pair_player', null, 500, false, null)
                """, owner.getId());

        session(40404, "pair_player", "CONNECT_ACCOUNT");
        assertThat(linkedAccount("D1")).isNull();
        String tampered = signedLaunch(20202, Instant.now(), "unknown_user").replace("unknown_user", "pair_player");
        mvc.perform(post("/api/league/telegram/session").contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("initData", tampered))))
                .andExpect(status().isUnauthorized());

        String playerSession = session(10101, "Pair_Player", "LINKED");
        assertThat(linkedAccount("D1")).isEqualTo(player.getId());
        assertThat(linkedAccount("S1")).isNull();
        session(10101, "new_handle", "LINKED");
        assertThat(linkedAccount("D8")).isNull();

        for (String username : List.of("pair_player", "duplicate", "archived", "reserved")) {
            session(20202, username, "NEEDS_HELP");
        }
        String outsiderSession = session(20202, null, "NEEDS_HELP");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_league_player WHERE account_id = ?",
                Integer.class, outsider.getId())).isZero();
        assertThat(linkedAccount("D7")).isEqualTo(owner.getId());

        mvc.perform(get("/api/league/telegram").header(LeagueTelegramController.SESSION_HEADER, playerSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canEnterScores").value(true))
                .andExpect(jsonPath("$.canPublishForOthers").value(false));
        mvc.perform(get("/api/league/telegram").header(LeagueTelegramController.SESSION_HEADER, outsiderSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canEnterScores").value(false));

        var own = new Publication(UUID.randomUUID(), null, List.of(new Score(List.of("D1","D2","D3","D5"), 6, 2)));
        var foreign = new Publication(UUID.randomUUID(), null, List.of(new Score(List.of("D8","D2","D3","D5"), 6, 2)));
        mvc.perform(post("/api/league/telegram/days").header(LeagueTelegramController.SESSION_HEADER, playerSession)
                        .contentType(APPLICATION_JSON).content(json.writeValueAsString(foreign)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/league/telegram/days").header(LeagueTelegramController.SESSION_HEADER, outsiderSession)
                        .contentType(APPLICATION_JSON).content(json.writeValueAsString(own)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/league/telegram/days").header(LeagueTelegramController.SESSION_HEADER, playerSession)
                        .contentType(APPLICATION_JSON).content(json.writeValueAsString(own)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].closing[0]").value(515));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_league_game", Integer.class)).isEqualTo(1);
    }

    private String session(long telegramId, String username, String expected) throws Exception {
        var response = mvc.perform(post("/api/league/telegram/session").contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("initData", signedLaunch(telegramId, Instant.now(), username)))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.membership").value(expected)).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray()).path("token").asText();
    }

    private Long linkedAccount(String ref) {
        return jdbc.queryForObject("SELECT account_id FROM community_league_player WHERE ref = ?", Long.class, ref);
    }

    private PlayerPadel connectedAccount(long telegramId) {
        var account = accounts.saveAndFlush(PlayerPadel.builder().nombre("Fixture").apellido("League")
                .email(UUID.randomUUID() + "@example.test").passwordHash("fixture").activo(true)
                .emailConfirmado(true).preferredLocale("ru").nivelJugador(Nivel.C7).build());
        jdbc.update("INSERT INTO player_telegram_connections (player_id, user_id, chat_id) VALUES (?, ?, ?)",
                account.getId(), telegramId, telegramId);
        return account;
    }
}
