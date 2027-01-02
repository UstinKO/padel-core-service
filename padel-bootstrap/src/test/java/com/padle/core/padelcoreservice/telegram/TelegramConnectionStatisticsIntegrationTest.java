package com.padle.core.padelcoreservice.telegram;
import com.padle.core.application.telegram.PlayerTelegramConnections.Preference;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.telegram.PlayerTelegramBookingStatistics;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Reason;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.ReasonCount;
import java.util.List;
import java.time.Instant;
import java.sql.Timestamp;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

import static com.padle.core.padelcoreservice.support.PlayerFixtures.playerUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"telegram.enabled=false", "app.scheduling.enabled=false"})
@AutoConfigureMockMvc
@Transactional
class TelegramConnectionStatisticsIntegrationTest {
    @Autowired PlayerRepository players;
    @Autowired PlayerTelegramConnections store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired PlayerTelegramBookingStatistics bookings;
    @Autowired PlayerTelegramBookingJourney journey;
    @MockitoBean PlayerTelegramProperties properties;
    @MockitoBean PlayerTelegramApi api;

    @Test void statisticsAreDisjointIgnoreInactiveAndDoNotDependOnSendingFlags() {
        var before = store.connectionStatistics();
        var connected = player(false, true);
        var declined = player(false, true);
        var whatsapp = player(false, true);
        var disabled = player(false, true);
        var ordinary = player(false, true);
        player(true, true);
        player(false, false);
        store.invitationDismissed(connected.getId(), true);
        store.invitationDismissed(declined.getId(), true);
        store.invitationDismissed(whatsapp.getId(), true);
        store.preference(whatsapp.getId(), Preference.WHATSAPP);
        connection(connected, true);
        connection(disabled, false);
        var result = store.connectionStatistics();
        assertThat(result.registered()-before.registered()).isEqualTo(5);
        assertThat(result.connected()-before.connected()).isEqualTo(1);
        assertThat(result.notConnected()-before.notConnected()).isEqualTo(2);
        assertThat(result.whatsapp()-before.whatsapp()).isEqualTo(1);
        assertThat(result.declined()-before.declined()).isEqualTo(1);
        assertThat(result.guests()-before.guests()).isEqualTo(1);
        assertThat(result.registered()).isEqualTo(result.connected()+result.notConnected()+result.whatsapp()+result.declined());
        assertThat(store.invitationDismissed(ordinary.getId())).isFalse();
        verifyNoInteractions(api);
    }

    @Test void ownInvitationChoiceSurvivesReadsAndPreservesChannelAndConnection() throws Exception {
        when(properties.enabled()).thenReturn(true);
        when(properties.pilotEnabled()).thenReturn(false);
        var player = player(false, true);
        store.preference(player.getId(), Preference.WHATSAPP);
        invitation(player, true);
        mvc.perform(get("/api/players/me/telegram").with(playerUser(player)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.invitationDismissed").value(true))
                .andExpect(jsonPath("$.preference").value("WHATSAPP"));
        invitation(player, false);
        assertThat(store.invitationDismissed(player.getId())).isFalse();
        store.preference(player.getId(), Preference.TELEGRAM);
        connection(player, true);
        var saved = store.connection(player.getId());
        invitation(player, true);
        assertThat(store.connection(player.getId())).isEqualTo(saved);
        verify(api, never()).send(anyLong(), anyString(), anyList());
    }

    @Test void invitationRequiresOwnPlayerCsrfAndExplicitBoolean() throws Exception {
        when(properties.enabled()).thenReturn(true);
        var player = player(false, true);
        mvc.perform(put("/api/players/me/telegram/invitation").with(playerUser(player))
                .contentType(MediaType.APPLICATION_JSON).content("{\"dismissed\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/players/me/telegram/invitation").with(playerUser(player)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().is4xxClientError());
        mvc.perform(put("/api/players/me/telegram/invitation").with(playerUser(player(true,true))).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"dismissed\":true}"))
                .andExpect(status().isConflict());
        assertThat(store.invitationDismissed(player.getId())).isFalse();
    }

    @Test void statisticsArePrivateNoStoreAndReadOnly() throws Exception {
        var before = store.connectionStatistics();
        mvc.perform(get("/api/admin/telegram/connections").with(user("admin").roles("SUPER_ADMIN")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.registered").value(before.registered()))
                .andExpect(jsonPath("$.guests").value(before.guests()))
                .andExpect(jsonPath("$.userId").doesNotExist());
        for (String role : new String[]{"PLAYER","OWNER","ORGANIZER","CLUB_ADMIN"}) {
            mvc.perform(get("/api/admin/telegram/connections").with(user("other").roles(role)))
                    .andExpect(status().isForbidden());
        }
        assertThat(store.connectionStatistics()).isEqualTo(before);
        verifyNoInteractions(api);
    }

    private void invitation(PlayerPadel player, boolean dismissed) throws Exception {
        mvc.perform(put("/api/players/me/telegram/invitation").with(playerUser(player)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"dismissed\":"+dismissed+"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.invitationDismissed").value(dismissed));
    }

    @Test void bookingStatisticsUseArgentinaCalendarDistinctPlayersAndDoNotCountFutureFacts() {
        var asOf = Instant.parse("2026-12-08T02:30:00Z");
        var times = java.util.List.of("2026-12-07T03:00:00Z", "2026-12-08T02:00:00Z",
                "2026-12-07T02:59:59Z", "2026-12-01T03:00:00Z", "2026-11-08T03:00:00Z",
                "2026-11-08T02:59:59Z", "2026-12-08T02:31:00Z");
        java.util.stream.IntStream.range(0, times.size()).forEach(index -> jdbc.update("""
                INSERT INTO player_telegram_booking_facts
                  (registration_id, cancellation_version, player_id, placement, created_at)
                VALUES (?, 0, ?, ?, ?)
                """, 9_186_900_000L + index, 9_186_900_000L + Math.max(0, index - 1),
                index == 1 ? "WAITLIST" : "CONFIRMED", Timestamp.from(Instant.parse(times.get(index)))));
        var result = bookings.statistics(asOf);
        assertThat(result.timeZone()).isEqualTo("America/Argentina/Buenos_Aires");
        assertThat(result.asOf()).isEqualTo(asOf);
        assertThat(result.today()).isEqualTo(new PlayerTelegramBookingStatistics.Counts(2, 1, 1, 1));
        assertThat(result.last7Days()).isEqualTo(new PlayerTelegramBookingStatistics.Counts(4, 3, 3, 1));
        assertThat(result.last30Days()).isEqualTo(new PlayerTelegramBookingStatistics.Counts(5, 4, 4, 1));
        assertThat(result.allTime()).isEqualTo(new PlayerTelegramBookingStatistics.Counts(6, 5, 5, 1));
        bookings.created(new PlayerTelegramBookingStatistics.Created(9_186_900_000L, 0, 9_186_900_000L,
                RegistrationStatus.CONFIRMED));
        assertThat(bookings.statistics(asOf)).isEqualTo(result);
        assertThat(journey.journey(asOf).allTime().bookedPlayers()).isZero();
        verifyNoInteractions(api);
    }

    @Test void bookingStatisticsArePrivateNoStoreAndHaveNoPersonalRows() throws Exception {
        var before = bookings.statistics(Instant.now()).allTime();
        mvc.perform(get("/api/admin/telegram/bookings/statistics").with(user("admin").roles("SUPER_ADMIN")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.allTime.registrations").value(before.registrations()))
                .andExpect(jsonPath("$.allTime.players").value(before.players()))
                .andExpect(jsonPath("$.allTime.mainDraw").value(before.mainDraw()))
                .andExpect(jsonPath("$.playerId").doesNotExist())
                .andExpect(jsonPath("$.chatId").doesNotExist());
        for (String role : new String[]{"PLAYER", "OWNER", "ORGANIZER", "ADMIN", "CLUB_ADMIN"}) {
            mvc.perform(get("/api/admin/telegram/bookings/statistics").with(user("other").roles(role)))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/admin/telegram/bookings/statistics")).andExpect(status().isUnauthorized());
        assertThat(bookings.statistics(Instant.now()).allTime()).isEqualTo(before);
        verifyNoInteractions(api);
    }

    @Test void journeyCountsDistinctPlayersOnIndependentStepsAndArgentinaBoundaries() {
        var asOf = Instant.parse("2026-12-08T02:30:00Z");
        step("one", 9_187_600_001L, "CATALOG", "NONE", "2026-12-07T03:00:00Z");
        step("repeat", 9_187_600_001L, "CATALOG", "NONE", "2026-12-08T02:00:00Z");
        for (String stage : new String[]{"EVENT", "ATTEMPT", "BOOKED"}) {
            step(stage, 9_187_600_002L, stage, "NONE", "2026-12-07T03:00:00Z");
        }
        step("yesterday", 9_187_600_003L, "CATALOG", "NONE", "2026-12-07T02:59:59Z");
        step("seven", 9_187_600_004L, "CATALOG", "NONE", "2026-12-01T03:00:00Z");
        step("thirty", 9_187_600_005L, "CATALOG", "NONE", "2026-11-08T03:00:00Z");
        step("old", 9_187_600_006L, "CATALOG", "NONE", "2026-11-08T02:59:59Z");
        step("future", 9_187_600_007L, "EVENT", "NONE", "2026-12-08T02:31:00Z");
        step("contact", 9_187_600_001L, "OUTCOME", "CONTACT_REQUIRED", "2026-12-07T03:00:00Z");
        step("contact2", 9_187_600_001L, "OUTCOME", "CONTACT_REQUIRED", "2026-12-08T02:00:00Z");
        step("level", 9_187_600_002L, "OUTCOME", "LEVEL_REQUIRED", "2026-12-01T03:00:00Z");
        var result = journey.journey(asOf);
        assertThat(result.timeZone()).isEqualTo("America/Argentina/Buenos_Aires");
        assertThat(result.asOf()).isEqualTo(asOf);
        assertThat(List.of(result.today().catalogPlayers(), result.last7Days().catalogPlayers(),
                result.last30Days().catalogPlayers(), result.allTime().catalogPlayers())).containsExactly(1L, 3L, 4L, 5L);
        assertThat(List.of(result.today().selectedPlayers(), result.today().attemptPlayers(),
                result.today().bookedPlayers())).containsExactly(1L, 1L, 1L);
        assertThat(result.today().outcomes()).contains(new ReasonCount(Reason.CONTACT_REQUIRED, 1));
        assertThat(result.today().outcomes()).contains(new ReasonCount(Reason.LEVEL_REQUIRED, 0));
        assertThat(result.last7Days().outcomes()).contains(new ReasonCount(Reason.LEVEL_REQUIRED, 1));
        verifyNoInteractions(api);
    }

    @Test void journeyApiIsPrivateNoStoreReadOnlyAndReturnsGenuineZero() throws Exception {
        var before = journey.journey(Instant.now()).allTime();
        assertThat(before.catalogPlayers()).isZero();
        assertThat(before.bookedPlayers()).isZero();
        mvc.perform(get("/api/admin/telegram/bookings/journey").with(user("admin").roles("SUPER_ADMIN")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.allTime.catalogPlayers").value(0))
                .andExpect(jsonPath("$.allTime.selectedPlayers").value(0))
                .andExpect(jsonPath("$.allTime.attemptPlayers").value(0))
                .andExpect(jsonPath("$.allTime.bookedPlayers").value(0))
                .andExpect(jsonPath("$.playerId").doesNotExist())
                .andExpect(jsonPath("$.callbackHash").doesNotExist());
        for (String role : new String[]{"PLAYER", "OWNER", "ORGANIZER", "ADMIN", "CLUB_ADMIN"}) {
            mvc.perform(get("/api/admin/telegram/bookings/journey").with(user("other").roles(role)))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/admin/telegram/bookings/journey")).andExpect(status().isUnauthorized());
        assertThat(journey.journey(Instant.now()).allTime()).isEqualTo(before);
        verifyNoInteractions(api);
    }

    private void step(String key, long playerId, String stage, String reason, String instant) {
        jdbc.update("INSERT INTO player_telegram_booking_steps(action_key,player_id,step,reason,created_at) VALUES (?,?,?,?,?)",
                "fixture-journey-" + key, playerId, stage, reason, Timestamp.from(Instant.parse(instant)));
    }

    private void connection(PlayerPadel player, boolean enabled) {
        long userId = 7_777_000_000L+player.getId();
        jdbc.update("INSERT INTO player_telegram_connections(player_id,user_id,chat_id,enabled) VALUES (?,?,?,?)",
                player.getId(), userId, userId, enabled);
    }

    private PlayerPadel player(boolean guest, boolean active) {
        return players.saveAndFlush(PlayerPadel.builder().nombre("Stats").apellido("Fixture")
                .email(UUID.randomUUID()+(guest?"@1padel.guest":"@example.test"))
                .passwordHash("fixture").preferredLocale("es").nivelJugador(Nivel.C9).activo(active).emailConfirmado(true).build());
    }
}
