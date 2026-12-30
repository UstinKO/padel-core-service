package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.identity.PlayerNameException;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.mapper.PlayerPrincipalMapper;
import com.padle.core.padelcoreservice.security.oauth2.OAuth2UserManagementService;
import com.padle.core.padelcoreservice.security.oauth2.PendingPlayerName;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.application.identity.PlayerProfileManagement;
import com.padle.core.padelcoreservice.service.RecaptchaService;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.players.latin-names.enabled=true", "recaptcha.enabled=false",
        "app.security.whitelisted-ips=127.0.0.1", "app.auth.google-enabled=false"})
@AutoConfigureMockMvc
@Transactional
class PlayerLatinNamesIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired PlayerRepository players;
    @Autowired PlayerProfiles profiles;
    @Autowired PlayerProfileManagement service;
    @Autowired OAuth2UserManagementService oauth;
    @MockitoBean EmailService mail;
    @MockitoBean RecaptchaService captcha;

    @Test
    void directApiRejectsCyrillicAndPublicPolicyIsReadableWithoutLogin() throws Exception {
        when(captcha.verify(null)).thenReturn(true);
        var email = UUID.randomUUID() + "@gmail.com";
        mvc.perform(post("/api/players/registro").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
                {"nombre":"Иван","apellido":"Ivanov","email":"%s","telefono":"+5491198765432",
                 "nivelJugador":"C7","password":"Fixture-password1!","confirmPassword":"Fixture-password1!"}
                """.formatted(email)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("nombre"))
                .andExpect(jsonPath("$.fieldErrors[0].code").value("NAME_LATIN"));
        assertThat(players.existsByEmail(email)).isFalse();
        mvc.perform(get("/api/public/player-name-policy"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.latinNamesEnabled").value(true));
    }

    @Test
    void webErrorKeepsTheFieldAndDoesNotCreateAPlayer() throws Exception {
        when(captcha.verify(null)).thenReturn(true);
        var email = UUID.randomUUID() + "@gmail.com";
        mvc.perform(post("/players/registro").with(csrf()).param("nombre", "Иван").param("apellido", "Ivanov")
                        .param("email", email).param("telefono", "+5491198765432").param("nivelJugador", "C7")
                        .param("password", "Fixture-password1!").param("confirmPassword", "Fixture-password1!"))
                .andExpect(status().isOk()).andExpect(view().name("registro"))
                .andExpect(model().attribute("latinPlayerNamesEnabled", true))
                .andExpect(model().attributeHasFieldErrorCode("registroRequest", "nombre", "NAME_LATIN"));
        assertThat(players.existsByEmail(email)).isFalse();
    }

    @Test
    void guestsCannotBypassTheRuleAndAccentsAreStoredInNfc() {
        assertThatThrownBy(() -> service.crearPerfilInvitado("Ivаn", "Ivanov", null, null, null))
                .isInstanceOf(PlayerNameException.class);
        var guest = service.crearPerfilInvitado("Jose\u0301", "Pen\u0303a", null, null, null);
        assertThat(guest.nombre()).isEqualTo("José");
        assertThat(guest.apellido()).isEqualTo("Peña");
    }

    @Test
    void unchangedOldNamesAndExistingGoogleLoginRemainAvailable() throws Exception {
        var old = oldPlayer();
        var principal = PlayerPrincipalMapper.INSTANCE.toPrincipal(profiles.findById(old.getId()).orElseThrow(), old.getPasswordHash());
        mvc.perform(put("/api/players/me").with(user(principal)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nombre":"Иван","apellido":"Иванов","email":"%s","telefono":"",
                                 "telegramUsername":"@latin_test","nivelJugador":"C7","preferredLocale":"ru"}
                                """.formatted(old.getEmail())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("Иван"));
        assertThat(oauth.requiresNameCompletion(old.getEmail(), "Другое", "Имя")).isFalse();
        assertThat(oauth.createOrUpdateUser(old.getEmail(), "Другое", "Имя", "google").profile().nombre()).isEqualTo("Иван");
    }

    @Test
    void pendingGoogleIdentityCannotUseThePlayerApiAndOnlyCreatesAfterNameConfirmation() throws Exception {
        var email = UUID.randomUUID() + "@gmail.com";
        assertThat(oauth.requiresNameCompletion(email, "Иван", "Иванов")).isTrue();
        var pending = new PendingPlayerName(email, "google", "Иван", "Иванов", Instant.now());
        var auth = new OAuth2AuthenticationToken(pending, pending.getAuthorities(), "google");
        var session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(auth));
        mvc.perform(get("/api/players/me").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/oauth2/name").session(session)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post("/api/oauth2/name").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Иван\",\"apellido\":\"Ivanov\"}"))
                .andExpect(status().isUnprocessableEntity());
        assertThat(profiles.existsByEmail(email)).isFalse();
        mvc.perform(post("/api/oauth2/name").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Ivan\",\"apellido\":\"Ivanov\"}"))
                .andExpect(status().is3xxRedirection());
        assertThat(profiles.findByEmail(email)).get().extracting(PlayerProfiles.Profile::nombre).isEqualTo("Ivan");
        mvc.perform(post("/api/oauth2/name").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Other\",\"apellido\":\"Player\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void pendingConfirmationStillRequiresCsrfAndExpires() throws Exception {
        var pending = new PendingPlayerName(UUID.randomUUID() + "@gmail.com", "google", "Иван", "Иванов", Instant.now().minusSeconds(901));
        var session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(new OAuth2AuthenticationToken(pending, pending.getAuthorities(), "google")));
        mvc.perform(post("/api/oauth2/name").session(session).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Ivan\",\"apellido\":\"Ivanov\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/oauth2/name").session(session)).andExpect(status().isUnauthorized());
    }

    private PlayerPadel oldPlayer() {
        return players.saveAndFlush(PlayerPadel.builder().nombre("Иван").apellido("Иванов")
                .email(UUID.randomUUID() + "@gmail.com").passwordHash("!isolated")
                .nivelJugador(Nivel.C7).activo(true).emailConfirmado(true).preferredLocale("ru").build());
    }
}
