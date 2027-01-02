package com.padle.core.padelcoreservice.controller.league;

import com.padle.core.application.identity.PlayerDirectory;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.league.LeagueAnnouncements;
import com.padle.core.application.league.LeagueStore;
import com.padle.core.application.league.LeagueStore.Score;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.config.LeagueTelegramProperties;
import com.padle.core.application.league.LeagueService;
import com.padle.core.application.league.LeagueService.Actor;
import com.padle.core.application.league.LeagueService.Publication;
import com.padle.core.padelcoreservice.league.LeagueTelegramAnnouncements;
import com.padle.core.padelcoreservice.league.LeagueTelegramSender;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.MessageSource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "recaptcha.enabled=false", "app.auth.google-enabled=false", "telegram.players.enabled=false",
        "telegram.players.bot-token=league-test-fixture", "app.league.telegram.enabled=true",
        "app.league.telegram.chat-id=-1009876543210", "app.league.telegram.mini-app-link=https://t.me/ExamplePadelBot/league",
        "app.league.telegram.destinations.1.chat-id=-1001234567890", "app.league.telegram.destinations.1.thread-id=17",
        "app.league.telegram.destinations.2.chat-id=-1009876543211",
        "app.league.telegram.destinations.3.chat-id=-1001234567890", "app.league.telegram.destinations.3.thread-id=33"
})
@AutoConfigureMockMvc
@Transactional
class LeagueTelegramIntegrationTest {
    private static final String FIXTURE_TOKEN = "league-test-fixture";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlayerRepository accounts;
    @Autowired ObjectMapper json;
    @Autowired LeagueTelegramAnnouncements announcements;
    @Autowired @Qualifier("telegramRestTemplate") RestTemplate telegram;
    @Autowired LeagueAnnouncements queue;
    @Autowired LeagueTelegramSender sender;
    @Autowired LeagueStore store;
    @Autowired PlayerDirectory directory;
    @Autowired PlayerProfiles profiles;
    @Autowired PlayerTelegramConnections connections;
    @Autowired MessageSource messages;

    @Test
    void verifiesTelegramIdentityAndPublishesOnlyForAMatchParticipant() throws Exception {
        var author = linkedAccount(10101);
        var otherMember = linkedAccount(20202);
        jdbc.update("INSERT INTO community_league_snapshot VALUES (true, now() - interval '1 day', 'telegram-fixture')");
        jdbc.update("""
                INSERT INTO community_league_player (ref, label, league, baseline, archived, account_id)
                VALUES ('D1', 'A', 1, 500, false, ?), ('D2', '@b_example', 1, 500, false, null),
                       ('D3', 'C', 3, 500, false, null), ('D4', 'D', 3, 500, false, null),
                       ('D5', 'E', 2, 500, false, ?)
                """, author.getId(), otherMember.getId());

        mvc.perform(get("/league/telegram")).andExpect(status().isOk()).andExpect(view().name("league"))
                .andExpect(header().doesNotExist("X-Frame-Options"))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors https://web.telegram.org")));
        mvc.perform(get("/login")).andExpect(header().string("X-Frame-Options", "DENY"));
        mvc.perform(get("/api/league/telegram")).andExpect(status().isUnauthorized());
        String signed = signedLaunch(10101, Instant.now());
        mvc.perform(post("/api/league/telegram/session").contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("initData", signed.replace("10101", "30303")))))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/league/telegram/session").contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("initData", signedLaunch(10101, Instant.now().minusSeconds(400))))))
                .andExpect(status().isUnauthorized());

        String spectator = session(30303);
        String other = session(20202);
        String participant = session(10101);
        mvc.perform(get("/api/league/telegram").header(LeagueTelegramController.SESSION_HEADER, spectator))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canEnterScores").value(false))
                .andExpect(jsonPath("$.players[0].rating").value(500))
                .andExpect(jsonPath("$.players[0].profileName").value("Fixture League"))
                .andExpect(jsonPath("$.players[1].label").value("@b_example"))
                .andExpect(jsonPath("$.players[1].profileName").doesNotExist());
        mvc.perform(get("/api/league/telegram").header(LeagueTelegramController.SESSION_HEADER, participant))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canEnterScores").value(true));
        mvc.perform(get("/api/league").header("Authorization", "Bearer " + participant))
                .andExpect(status().isUnauthorized());

        var day = UUID.randomUUID();
        var players = List.of("D1", "D2", "D3", "D4");
        var scores = List.of(new Score(players, 6, 2), new Score(players, 6, 3));
        String publication = json.writeValueAsString(new Publication(day, null, scores, 3));
        for (String denied : List.of(spectator, other)) {
            mvc.perform(post("/api/league/telegram/days").header(LeagueTelegramController.SESSION_HEADER, denied)
                            .contentType(APPLICATION_JSON).content(publication))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/league/telegram/days").header(LeagueTelegramController.SESSION_HEADER, participant)
                        .contentType(APPLICATION_JSON).content(json.writeValueAsString(new Publication(day, null, scores, 2))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("publicationLeague"));
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/league/telegram/days").header(LeagueTelegramController.SESSION_HEADER, participant)
                            .contentType(APPLICATION_JSON).content(publication))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].closing[0]").value(515));
        }
        mvc.perform(get("/api/league/telegram").header(LeagueTelegramController.SESSION_HEADER, spectator))
                .andExpect(jsonPath("$.history[0].score.a").value(6))
                .andExpect(jsonPath("$.history[0].canConfirm").value(false));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_league_telegram", Integer.class)).isEqualTo(1);
        MockRestServiceServer server = MockRestServiceServer.bindTo(telegram).build();
        server.expect(requestTo("https://api.telegram.org/botleague-test-fixture/sendRichMessage"))
                .andExpect(request -> {
                    var message = json.readTree(((MockClientHttpRequest) request).getBodyAsString());
                    assertThat(message.path("chat_id").asLong()).isEqualTo(-1001234567890L);
                    assertThat(message.path("message_thread_id").asInt()).isEqualTo(33);
                    assertThat(message.path("rich_message").path("html").asText())
                            .contains("<h2>Лига 3", "<table striped compact>", "<b>6:2</b>", "<b>−15</b>",
                                    "https://t.me/b_example", "Итог игрового дня", "<b>527</b>", "<b>+27</b>")
                            .doesNotContain("1-PADEL", "Fixture League");
                    assertThat(message.path("reply_markup").path("inline_keyboard").path(0).path(0).path("url").asText())
                            .isEqualTo("https://t.me/ExamplePadelBot/league?startapp=liga_3");
                    assertThat(message.path("reply_markup").path("inline_keyboard").path(0).path(0).path("text").asText())
                            .isEqualTo("Внести результаты");
                })
                .andRespond(withSuccess("{\"ok\":true,\"result\":{\"message_id\":1001}}", APPLICATION_JSON));
        announcements.deliverNext();
        announcements.deliverNext();
        server.verify();
        assertThat(jdbc.queryForObject("SELECT state FROM community_league_telegram", String.class)).isEqualTo("SENT");

        var cancellation = "{\"version\":1,\"reason\":\"Тестовый сет\"}";
        mvc.perform(post("/api/league/telegram/games/{id}/void", day + "-1")
                        .contentType(APPLICATION_JSON).content(cancellation))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/league/telegram/games/{id}/void", day + "-1")
                        .header(LeagueTelegramController.SESSION_HEADER, participant).contentType(APPLICATION_JSON).content(cancellation))
                .andExpect(status().isForbidden());
        jdbc.update("INSERT INTO community_league_scorekeeper (account_id, granted_by) VALUES (?, 'fixture')", otherMember.getId());
        mvc.perform(post("/api/league/telegram/games/{id}/void", day + "-1")
                        .header(LeagueTelegramController.SESSION_HEADER, other).contentType(APPLICATION_JSON).content(cancellation))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/league/telegram").header(LeagueTelegramController.SESSION_HEADER, spectator))
                .andExpect(jsonPath("$.players[0].rating").value(515))
                .andExpect(jsonPath("$.history[0].opening[0]").value(500))
                .andExpect(jsonPath("$.history[1].status").value("voided"));
        assertThat(jdbc.queryForObject("SELECT moderator FROM community_league_correction", String.class))
                .isEqualTo("telegram:" + otherMember.getId());
    }

    @Test
    void sendsTheSingleScorekeeperOnePrivateReceiptWhenGroupRoutingIsDisabled() {
        long telegramId = 10102;
        var owner = linkedAccount(telegramId);
        var settings = new LeagueTelegramProperties(true, URI.create("https://t.me/ExamplePadelBot/league"), null, "ru");
        var privateAnnouncements = new LeagueTelegramAnnouncements(settings, queue, sender, messages, connections, owner.getId());
        var league = new LeagueService(store, privateAnnouncements, directory, profiles, owner.getId(), 0, false);
        var actor = new Actor(owner.getId(), "fixture", false);
        jdbc.update("INSERT INTO community_league_snapshot VALUES (true, now() - interval '1 day', 'telegram-private')");
        jdbc.update("""
                INSERT INTO community_league_player (ref, label, league, baseline, archived)
                VALUES ('D1', 'A', 1, 500, false), ('D2', 'B', 1, 500, false),
                       ('D3', 'C', 1, 500, false), ('D4', 'D', 1, 500, false)
                """);
        var publication = new Publication(UUID.randomUUID(), null,
                List.of(new Score(List.of("D1", "D2", "D3", "D4"), 6, 2)));
        league.publish(actor, publication);
        league.publish(actor, publication);

        MockRestServiceServer server = MockRestServiceServer.bindTo(telegram).build();
        server.expect(requestTo("https://api.telegram.org/botleague-test-fixture/sendRichMessage"))
                .andExpect(request -> {
                    var message = json.readTree(((MockClientHttpRequest) request).getBodyAsString());
                    assertThat(message.path("chat_id").asLong()).isEqualTo(telegramId);
                    assertThat(message.path("message_thread_id").isNull() || message.path("message_thread_id").isMissingNode()).isTrue();
                    assertThat(message.path("rich_message").path("html").asText()).contains("Лига 1", "<b>6:2</b>", "Итог игрового дня");
                })
                .andRespond(withSuccess("{\"ok\":true,\"result\":{\"message_id\":1002}}", APPLICATION_JSON));
        privateAnnouncements.deliverNext();
        privateAnnouncements.deliverNext();
        server.verify();
        assertThat(jdbc.queryForObject("SELECT state FROM community_league_telegram", String.class)).isEqualTo("SENT");
    }

    @Test
    void preservesOnePhotoNotificationWhenTheSamePublicationIsRetried() throws Exception {
        var author = linkedAccount(10101);
        jdbc.update("INSERT INTO community_league_snapshot VALUES (true, now() - interval '1 day', 'photo-fixture')");
        jdbc.update("""
                INSERT INTO community_league_player (ref, label, league, baseline, archived, account_id)
                VALUES ('D1', 'A', 1, 500, false, ?), ('D2', 'B', 1, 500, false, null),
                       ('D3', 'C', 1, 500, false, null), ('D4', 'D', 1, 500, false, null)
                """, author.getId());
        String token = session(10101);
        var id = UUID.randomUUID();
        var publication = new Publication(id, null, List.of(new Score(List.of("D1", "D2", "D3", "D4"), 6, 2)), 1);
        var requestPart = new MockMultipartFile("publication", "", "application/json", json.writeValueAsBytes(publication));
        var malformed = new MockMultipartFile("photo", "bad.jpg", "image/jpeg", new byte[]{1, 2, 3});
        var jpeg = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "jpeg", jpeg);
        var photo = new MockMultipartFile("photo", "match.jpg", "image/jpeg", jpeg.toByteArray());

        mvc.perform(multipart("/api/league/telegram/days/photo").file(requestPart).file(malformed)
                        .header(LeagueTelegramController.SESSION_HEADER, token))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("photo"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_league_day", Integer.class)).isZero();

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(multipart("/api/league/telegram/days/photo").file(requestPart).file(photo)
                            .file(new MockMultipartFile("caption", "", "text/plain", "После игры".getBytes(StandardCharsets.UTF_8)))
                            .header(LeagueTelegramController.SESSION_HEADER, token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].score.a").value(6));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_league_game", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_league_telegram", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT photo_caption FROM community_league_telegram", String.class))
                .isEqualTo("После игры");
        assertThat(jdbc.queryForObject("SELECT octet_length(photo_jpeg) FROM community_league_telegram", Integer.class))
                .isPositive();

        MockRestServiceServer server = MockRestServiceServer.bindTo(telegram).build();
        server.expect(requestTo("https://api.telegram.org/botleague-test-fixture/sendRichMessage"))
                .andExpect(request -> {
                    assertThat(request.getHeaders().getContentType()).matches(MediaType.MULTIPART_FORM_DATA::isCompatibleWith);
                    assertThat(((MockClientHttpRequest) request).getBodyAsString())
                            .contains("name=\"match_photo\"","attach://match_photo",
                                    "tg://photo?id=match-photo","<figcaption>После игры</figcaption>","<b>6:2</b>");
                })
                .andRespond(withSuccess("{\"ok\":true,\"result\":{\"message_id\":1003}}", APPLICATION_JSON));
        announcements.deliverNext();
        announcements.deliverNext();
        server.verify();
        assertThat(jdbc.queryForObject("SELECT state FROM community_league_telegram", String.class)).isEqualTo("SENT");
    }

    private String session(long userId) throws Exception {
        var response = mvc.perform(post("/api/league/telegram/session").contentType(APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("initData", signedLaunch(userId, Instant.now())))))
                .andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray()).path("token").asText();
    }

    private PlayerPadel linkedAccount(long telegramId) {
        var account = accounts.saveAndFlush(PlayerPadel.builder().nombre("Fixture").apellido("League")
                .email(UUID.randomUUID() + "@example.test").passwordHash("fixture").activo(true)
                .emailConfirmado(true).preferredLocale("ru").nivelJugador(Nivel.C7).build());
        jdbc.update("INSERT INTO player_telegram_connections (player_id, user_id, chat_id) VALUES (?, ?, ?)",
                account.getId(), telegramId, telegramId);
        return account;
    }

    private static String signedLaunch(long userId, Instant now) throws Exception {
        return signedLaunch(userId, now, null);
    }

    static String signedLaunch(long userId, Instant now, String username) throws Exception {
        String user = "{\"id\":" + userId + ",\"first_name\":\"Fixture\""
                + (username == null ? "" : ",\"username\":\"" + username + "\"") + "}";
        String date = Long.toString(now.getEpochSecond());
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("WebAppData".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] key = mac.doFinal(FIXTURE_TOKEN.getBytes(StandardCharsets.UTF_8));
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal(("auth_date=" + date + "\nuser=" + user)
                .getBytes(StandardCharsets.UTF_8)));
        return "user=" + URLEncoder.encode(user, StandardCharsets.UTF_8) + "&auth_date=" + date + "&hash=" + signature;
    }
}
