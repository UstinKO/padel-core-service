package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.identity.PlayerNameInventory;
import com.padle.core.application.identity.PlayerNameInventoryReport;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.security.whitelisted-ips=127.0.0.1", "app.auth.google-enabled=false"})
@AutoConfigureMockMvc
@Transactional
class PlayerNameInventoryIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired PlayerRepository players;
    @Autowired PlayerNameInventory inventory;
    @Autowired ObjectMapper json;

    @Test
    void reportRequiresSuperAdminAndDoesNotChangeNamesOrProfileCount() throws Exception {
        var old = players.saveAndFlush(PlayerPadel.builder().nombre("Иван").apellido("Иванов")
                .email(UUID.randomUUID() + "@1padel.guest").passwordHash("!isolated-fixture")
                .nivelJugador(Nivel.C7).activo(true).emailConfirmado(true).preferredLocale("ru").build());
        var count = players.count();
        mvc.perform(get("/api/admin/players/name-inventory")).andExpect(status().isUnauthorized());
        for (var role : new String[]{"PLAYER", "ADMIN", "ORGANIZER", "OWNER", "CLUB_ADMIN"}) {
            mvc.perform(get("/api/admin/players/name-inventory").with(user("fixture").roles(role)))
                    .andExpect(status().isForbidden());
        }
        var response = mvc.perform(get("/api/admin/players/name-inventory").with(user("fixture").roles("SUPER_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=player-name-inventory.json"))
                .andExpect(jsonPath("$.approvalStatus").value("REVIEW_REQUIRED"))
                .andReturn();
        var report = json.readValue(response.getResponse().getContentAsByteArray(), PlayerNameInventoryReport.Report.class);
        assertThat(report.profiles()).anySatisfy(row -> {
            assertThat(row.id()).isEqualTo(old.getId());
            assertThat(row.firstNameBefore()).isEqualTo("Иван");
            assertThat(row.firstNameProposal()).isEqualTo("Ivan");
        });
        var snapshot = inventory.read();
        assertThat(snapshot.profiles()).anySatisfy(profile -> {
            assertThat(profile.id()).isEqualTo(old.getId());
            assertThat(profile.guest()).isTrue();
            assertThat(profile.firstName()).isEqualTo("Иван");
        });
        assertThat(players.count()).isEqualTo(count);
        assertThat(players.findById(old.getId()).orElseThrow().getNombre()).isEqualTo("Иван");
    }
}
