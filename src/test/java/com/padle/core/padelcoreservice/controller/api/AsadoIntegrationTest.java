package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.community.AsadoModels.*;
import com.padle.core.application.community.AsadoService;
import com.padle.core.application.tournament.*;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.community.JdbcAsadoStore;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import static com.padle.core.padelcoreservice.support.PlayerFixtures.playerUser;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "app.community.asado.tournament-id=100001749", "app.community.asado.registration-open=true",
        "app.community.asado.unit-price=20000.00", "app.analytics.meta.enabled=false",
        "app.analytics.meta.access-token=", "spring.mail.username=", "spring.mail.password=",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test",
        "recaptcha.site-key=test", "recaptcha.secret-key=test"
})
@AutoConfigureMockMvc
@Transactional
class AsadoIntegrationTest {
    private static final long EVENT = 100001749;
    private static final long ORGANIZER = 174950;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AsadoService asado;
    @Autowired PlayerRepository players;
    @Autowired ClubRepository clubs;
    @Autowired TournamentRepository tournaments;
    @MockitoBean EmailService email;

    @Test
    void requiresAccountCsrfAndTelegramEvenWhenProfileHasTelephone() throws Exception {
        var player = player(); event();
        mvc.perform(get("/api/players/me/asado").accept("application/json")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/players/me/asado").with(playerUser(player)).contentType("application/json")
                .content(input("@valid_name", 2, 0))).andExpect(status().isForbidden());
        mvc.perform(put("/api/players/me/asado").with(playerUser(player)).with(csrf()).param("lang", "ru")
                .contentType("application/json").content(input("+5491123456789", 2, 0)))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ASADO_TELEGRAM_REQUIRED"))
                .andExpect(jsonPath("$.detail").value(containsString("Telegram"), String.class));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_asado_signup", Long.class)).isZero();
    }

    @Test
    void persistsOwnSignupAcrossServiceInstancesWithoutChangingGameRegistrationOrProfile() throws Exception {
        var player = player(); event();
        mvc.perform(put("/api/players/me/asado").with(playerUser(player)).with(csrf()).contentType("application/json")
                .content(input("https://t.me/Valid_Name", 2, 0)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.telegram").value("@valid_name")).andExpect(jsonPath("$.total").value(40000))
                .andExpect(jsonPath("$.amountPaid").value(0)).andExpect(jsonPath("$.version").value(1));
        mvc.perform(put("/api/players/me/asado").with(playerUser(player)).with(csrf()).contentType("application/json")
                .content(input("@valid_name", 2, 0))).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(get("/players/dashboard").with(playerUser(player)).param("lang", "ru"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("data-asado-cabinet")))
                .andExpect(content().string(not(containsString("community-asado-dashboard.js"))));
        var reopened = new AsadoService(new JdbcAsadoStore(jdbc), asado.settings());
        assertThat(reopened.overview(player.getId()).signup().orElseThrow().people()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_asado_change WHERE tournament_id=?", Long.class, EVENT)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tournament_registrations_db WHERE tournament_id=?", Long.class, EVENT)).isZero();
        assertThat(players.findById(player.getId()).orElseThrow().getTelegramUsername()).isEqualTo(player.getTelegramUsername());
        mvc.perform(get("/api/players/me/asado").with(playerUser(player())).accept("application/json"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.signup").isEmpty());
    }

    @Test
    void onlyEventOrganizerCanReadContactsAndConfirmPaymentsAndMoneySurvivesCancellation() throws Exception {
        var player = player(); event();
        asado.save(player.getId(), new Input("@valid_name", 2, PaymentMethod.ON_SITE, 0));
        mvc.perform(get("/api/admin/community/asado").with(playerUser(player)).accept("application/json"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/community/asado").with(user(owner(ORGANIZER + 1))).accept("application/json"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/community/asado").with(user(owner(ORGANIZER))).accept("application/json"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totals.people").value(2))
                .andExpect(jsonPath("$.signups[0].telegramUrl").value("https://t.me/valid_name"));
        mvc.perform(put("/api/admin/community/asado/" + player.getId() + "/payment")
                .with(user(owner(ORGANIZER))).with(csrf()).contentType("application/json")
                .content("{\"amount\":40000,\"version\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amountPaid").value(40000));
        assertThat(jdbc.queryForObject("""
                SELECT actor_id FROM community_asado_change
                WHERE tournament_id=? AND player_id=? AND version=2 AND organizer
                """, Long.class, EVENT, player.getId())).isEqualTo(ORGANIZER);
        mvc.perform(put("/api/players/me/asado").with(playerUser(player)).with(csrf()).contentType("application/json")
                .content(input("@valid_name", 1, 1))).andExpect(status().isConflict());
        mvc.perform(post("/api/players/me/asado/cancel").with(playerUser(player)).with(csrf()).contentType("application/json")
                .content("{\"version\":2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.amountPaid").value(40000)).andExpect(jsonPath("$.overpaid").value(40000));
        assertThat(asado.register().totals().people()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM community_asado_change WHERE tournament_id=?", Long.class, EVENT)).isEqualTo(3);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void parallelFirstSubmissionCreatesOneBookingAndOneAuditEntry() throws Exception {
        var player = player(); var tournament = event();
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> { start.await(); return asado.save(player.getId(), new Input("@valid_name", 2, PaymentMethod.TRANSFER, 0)); });
            var second = pool.submit(() -> { start.await(); return asado.save(player.getId(), new Input("@valid_name", 2, PaymentMethod.TRANSFER, 0)); });
            start.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS).version()).isEqualTo(1);
            assertThat(second.get(10, TimeUnit.SECONDS).version()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM community_asado_change WHERE tournament_id=?", Long.class, EVENT)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
            jdbc.update("DELETE FROM community_asado_change WHERE tournament_id=?", EVENT);
            jdbc.update("DELETE FROM community_asado_signup WHERE tournament_id=?", EVENT);
            jdbc.update("DELETE FROM tournaments_db WHERE id=?", EVENT);
            players.deleteById(player.getId()); clubs.deleteById(tournament.getClubId());
            jdbc.update("DELETE FROM owners_db WHERE id=?", ORGANIZER);
        }
    }

    @Test
    void realPagesRequireAccountReturnToAsadoAndKeepAdminRegisterPrivate() throws Exception {
        event(); var player = player();
        mvc.perform(get("/community/asado").param("lang", "ru"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrlPattern("/login?destination=*"));
        mvc.perform(get("/community/asado").with(playerUser(player)).param("lang", "ru"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Твой Telegram")))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Content-Security-Policy", containsString("connect-src 'self'")));
        mvc.perform(get("/admin/community/asado").with(user(owner(ORGANIZER + 1))))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/error/403"));
        mvc.perform(get("/admin/community/asado").with(user(owner(ORGANIZER))).param("lang", "ru"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("asado-register")));
    }

    private PlayerPadel player() {
        return players.saveAndFlush(PlayerPadel.builder().nombre("Asado").apellido("Test")
                .email(UUID.randomUUID() + "@example.test").passwordHash("test-hash").activo(true)
                .emailConfirmado(true).telefono("+54911" + java.util.concurrent.ThreadLocalRandom.current().nextInt(10000000, 99999999))
                .telegramUsername("@old_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20))
                .nivelJugador(Nivel.C9).preferredLocale("ru").build());
    }

    private Tournament event() {
        jdbc.update("INSERT INTO owners_db(id, email, password, first_name, last_name, role, is_active) VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING",
                ORGANIZER, "asado-test-owner@example.test", "test-hash", "Asado", "Owner", "ORGANIZER", true);
        var club = clubs.saveAndFlush(Club.builder().nombre("Asado test " + UUID.randomUUID()).isActive(true).build());
        var event = tournaments.saveAndFlush(Tournament.builder().nombre("Asado linked game").clubId(club.getId())
                .ownerId(ORGANIZER).fechaInicio(LocalDate.now().plusDays(10)).horaInicio(LocalTime.NOON)
                .tipo(TournamentType.CANCHA_ABIERTA).modalidad(Modalidad.INDIVIDUAL).generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.TODOS).cupoMax(28).precio(new BigDecimal("40000"))
                .moneda("ARS").estado(TournamentStatus.REGISTRO_ABIERTO).contactoOrganizador("test@example.test").build());
        jdbc.update("UPDATE tournaments_db SET id=? WHERE id=?", EVENT, event.getId());
        return event;
    }

    private Owner owner(long id) { return Owner.builder().id(id).email("asado-owner@example.test").role(OwnerRole.ORGANIZER).build(); }

    private String input(String telegram, int people, int version) {
        return "{\"telegram\":\"%s\",\"people\":%d,\"paymentMethod\":\"TRANSFER\",\"version\":%d}".formatted(telegram, people, version);
    }
}
