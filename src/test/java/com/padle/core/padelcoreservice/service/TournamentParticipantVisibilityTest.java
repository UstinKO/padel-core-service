package com.padle.core.padelcoreservice.service;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.tournament.TournamentVisibility;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = {
        "spring.mail.username=test@example.com", "spring.mail.password=test-password",
        "spring.security.oauth2.client.registration.google.client-id=test-client-id",
        "spring.security.oauth2.client.registration.google.client-secret=test-client-secret",
        "recaptcha.site-key=test-site-key", "recaptcha.secret-key=test-secret-key"
})
class TournamentParticipantVisibilityTest {
    @Autowired private TournamentService tournaments;
    @Autowired private ClubRepository clubs;
    @Autowired private MockMvc mvc;

    @ParameterizedTest
    @EnumSource(TournamentType.class)
    void defaultsToVisibleAndPreservesHiddenValueOnLegacyUpdate(TournamentType type) {
        var input = input(type);
        var created = tournaments.createTournament(input, 1L);
        assertThat(created.getMostrarParticipantes()).isTrue();

        input.setMostrarParticipantes(false);
        var hidden = tournaments.updateTournament(created.getId(), input, admin()).orElseThrow();
        assertThat(hidden.getMostrarParticipantes()).isFalse();
        assertThat(tournaments.getTournamentDtoById(created.getId()).orElseThrow().getMostrarParticipantes()).isFalse();

        input.setMostrarParticipantes(null);
        input.setVisibilidad(TournamentVisibility.SOLO_POR_ENLACE);
        var legacy = tournaments.updateTournament(created.getId(), input, admin()).orElseThrow();
        assertThat(legacy.getMostrarParticipantes()).isFalse();
        assertThat(legacy.getVisibilidad()).isEqualTo(TournamentVisibility.SOLO_POR_ENLACE);

        input.setMostrarParticipantes(true);
        assertThat(tournaments.updateTournament(created.getId(), input, admin()).orElseThrow()
                .getMostrarParticipantes()).isTrue();
    }

    @Test
    void createsHiddenEventAndCopiesItsSetting() throws Exception {
        var input = input(TournamentType.AMERICANO_TEAMS);
        input.setMostrarParticipantes(false);
        var created = tournaments.createTournament(input, 1L);
        assertThat(created.getMostrarParticipantes()).isFalse();
        mvc.perform(get("/admin/tournaments/{id}/copy", created.getId()).with(user(admin())))
                .andExpect(status().isOk())
                .andExpect(model().attribute("tournament", hasProperty("mostrarParticipantes", is(false))));
    }

    @Test
    void newFormStartsWithVisibleRoster() throws Exception {
        mvc.perform(get("/admin/tournaments/new").with(user(admin())))
                .andExpect(status().isOk())
                .andExpect(model().attribute("tournament", hasProperty("mostrarParticipantes", is(true))));
    }

    private Owner admin() {
        return Owner.builder().id(1L).email("roster@example.test").role(OwnerRole.SUPER_ADMIN).build();
    }

    private TournamentDto input(TournamentType type) {
        var club = clubs.save(Club.builder().nombre("Roster " + UUID.randomUUID()).isActive(true).build());
        return TournamentDto.builder().clubId(club.getId()).fechaInicio(LocalDate.now().plusDays(7))
                .horaInicio(LocalTime.of(13, 0)).generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.TODOS.name()).tipo(type)
                .modalidad(type == TournamentType.AMERICANO_TEAMS ? Modalidad.DOBLES : Modalidad.INDIVIDUAL)
                .cupoMax(16).precio(BigDecimal.TEN).moneda("ARS").contactoOrganizador("+5491123456789").build();
    }
}
