package com.padle.core.padelcoreservice.config.spa;

import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.persistence.identity.PlayerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.List;

import static com.padle.core.padelcoreservice.support.PlayerFixtures.playerUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
        "app.spa.routes="
})
class SpaRoutingDisabledIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PlayerRepository players;

    @Test
    void currentProductionRoutesAreNotForwardedToSpa() throws Exception {
        var root = mockMvc.perform(get("/"))
                .andReturn();
        var tournaments = mockMvc.perform(get("/torneos"))
                .andReturn();

        assertThat(root.getResponse().getForwardedUrl()).isNotEqualTo("/web/index.html");
        assertThat(tournaments.getResponse().getForwardedUrl()).isNotEqualTo("/web/index.html");
    }

    @Test
    void anonymousVisitorAndPlayerReceiveTheExistingPublicHome() throws Exception {
        for (var language : List.of("es", "ru", "en")) {
            for (var request : List.of(get("/").param("lang", language),
                    get("/").param("lang", language).with(user("player").roles("PLAYER")))) {
                var result = mockMvc.perform(request)
                        .andExpect(status().isOk())
                        .andExpect(view().name("index"))
                        .andReturn();
                assertThat(result.getResponse().getContentAsString())
                        .contains("id=\"home-intro-title\"", "id=\"filterForm\"", "id=\"applyFilters\"")
                        .doesNotContain("public-home", "/css/home.css", "id=\"root\"",
                                "home-camp", "camp-mendoza.1-padel.com", "utm_content=homepage_banner");
            }
        }
    }

    @Test
    @Transactional
    void signedInPlayerSeesOriginalCabinetWithCardActions() throws Exception {
        var player = players.save(PlayerPadel.builder()
                .nombre("Preview").apellido("Player").email(UUID.randomUUID() + "@example.test")
                .passwordHash("fixture").nivelJugador(Nivel.C7).preferredLocale("es")
                .activo(true).emailConfirmado(true).build());
        var response = mockMvc.perform(get("/players/dashboard").with(playerUser(player)))
                .andExpect(status().isOk())
                .andExpect(view().name("players/dashboard"))
                .andReturn().getResponse();
        assertThat(response.getContentAsString())
                .contains("id=\"tabMisTorneos\"", "id=\"tabHistorial\"", "id=\"dashboardEventActions\"")
                .containsPattern("/css/dashboard-event-actions(?:-[a-f0-9]{32})?\\.css")
                .containsPattern("/js/dashboard-event-actions(?:-[a-f0-9]{32})?\\.js")
                .doesNotContain("id=\"root\"", "id=\"participationRequests\"")
                .doesNotContainPattern("/js/participation(?:-[a-f0-9]{32})?\\.js");
    }

    @Test
    @Transactional
    void legacyAliasKeepsTheSameViewAndRedirectsOwnerToAdmin() throws Exception {
        var player = players.save(PlayerPadel.builder()
                .nombre("Legacy").apellido("Player").email(UUID.randomUUID() + "@example.test")
                .passwordHash("fixture").nivelJugador(Nivel.C7).preferredLocale("es")
                .activo(true).emailConfirmado(true).build());
        var owner = Owner.builder().id(player.getId()).email("owner@example.test")
                .role(OwnerRole.ORGANIZER).build();

        for (String path : List.of("/players/dashboard", "/legacy/players/dashboard")) {
            mockMvc.perform(get(path).with(playerUser(player)))
                    .andExpect(status().isOk())
                    .andExpect(view().name("players/dashboard"));
            mockMvc.perform(get(path).with(user(owner))).andExpect(redirectedUrl("/admin"));
        }
    }

    @Test
    void unknownAuthenticatedRouteRemainsNotFound() throws Exception {
        mockMvc.perform(get("/route-that-does-not-exist").with(user("tester")))
                .andExpect(status().isNotFound());
    }
}
