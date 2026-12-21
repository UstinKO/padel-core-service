package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.padelcoreservice.model.*;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.mapper.PlayerPrincipalMapper;
import com.padle.core.persistence.identity.PasswordResetToken;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.identity.PlayingSide;
import com.padle.core.persistence.identity.PasswordResetTokenRepository;
import com.padle.core.padelcoreservice.service.*;
import com.padle.core.padelcoreservice.support.OwnerFixtures;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.security.oauth2.OAuth2PlayerPrincipal;
import com.padle.core.padelcoreservice.security.oauth2.OAuth2UserManagementService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import com.padle.core.padelcoreservice.dto.RegistroRequestDto;
import jakarta.persistence.EntityManager;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import static com.padle.core.padelcoreservice.support.PlayerFixtures.oauthPrincipal;
import static com.padle.core.padelcoreservice.support.PlayerFixtures.playerUser;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"recaptcha.enabled=false", "app.security.whitelisted-ips=127.0.0.1", "app.auth.google-enabled=false"})
@AutoConfigureMockMvc
@Transactional
class AccountIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired EntityManager entityManager;
    @Autowired PlayerRepository players;
    @Autowired OwnerFixtures owners;
    @Autowired PasswordEncoder encoder;
    @Autowired PasswordResetTokenRepository tokens;
    @Autowired OAuth2UserManagementService oauthUsers;
    @Autowired PlayerService playerService;
    @MockitoBean EmailService email;
    @MockitoBean RecaptchaService captcha;
    private PlayerPadel player() {
        return players.save(PlayerPadel.builder().nombre("Maria").apellido("Garcia")
                .email(UUID.randomUUID()+"@gmail.com").passwordHash(encoder.encode("secret-password"))
                .nivelJugador(Nivel.C7).activo(true).emailConfirmado(true).telegramUsername("@player_"+UUID.randomUUID().toString().replace("-", "").substring(0,20))
                .preferredLocale("es").build());
    }
    private String update(PlayerPadel p) {
        return "{\"nombre\":\"Changed\",\"apellido\":\"Garcia\",\"email\":\""+p.getEmail()+"\",\"telefono\":\"\",\"telegramUsername\":\""+p.getTelegramUsername()+"\",\"nivelJugador\":\"C7\",\"preferredLocale\":\"ru\"}";
    }

    @Test
    void emailConfirmationPersistsTheProfileAndConsumesTheCode() throws Exception {
        PlayerPadel player = player();
        String code = UUID.randomUUID().toString();
        player.setCodigoConfirmacion(code);
        player.setEmailConfirmado(false);
        player.setPreferredLocale("en");
        player.setPlayingSide(PlayingSide.LEFT);

        var response = playerService.confirmarEmail(code);

        assertThat(response.getId()).isEqualTo(player.getId());
        assertThat(response.getEmail()).isEqualTo(player.getEmail());
        assertThat(response.getNombreCompleto()).isEqualTo(player.getNombreCompleto());
        assertThat(response.getPlayingSide()).isEqualTo(PlayingSide.LEFT);
        assertThat(response.isEmailConfirmado()).isTrue();
        assertThat(response.getFechaConfirmacionEmail()).isNotNull();
        players.flush();
        entityManager.clear();
        var stored = players.findById(player.getId()).orElseThrow();
        assertThat(stored.isEmailConfirmado()).isTrue();
        assertThat(stored.getCodigoConfirmacion()).isNull();

        mvc.perform(get("/players/confirmar-email").param("codigo", code))
                .andExpect(redirectedUrl("/login?error=confirm"));
        verify(email, times(1)).sendWelcomeEmail(player.getEmail(), player.getNombre(), Locale.ENGLISH);
    }

    @Test
    void confirmedAccountWithAnOldCodeKeepsTheExistingErrorResponse() throws Exception {
        PlayerPadel player = player();
        String code = UUID.randomUUID().toString();
        player.setCodigoConfirmacion(code);
        mvc.perform(get("/players/confirmar-email").param("codigo", code))
                .andExpect(redirectedUrl("/login?error=confirm"));

        verify(email, never()).sendWelcomeEmail(any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"C3", "С3"})
    void signupKeepsTheCanonicalNewLevel(String level) throws Exception {
        when(captcha.verify(null)).thenReturn(true);
        String address = UUID.randomUUID()+"@gmail.com";
        mvc.perform(post("/players/registro").with(csrf())
                        .param("nombre", "Учебный").param("apellido", "Участник")
                        .param("email", address).param("nivelJugador", level).param("telefono", "+5491199994567")
                        .param("password", "Fixture-Password1!").param("confirmPassword", "Fixture-Password1!"))
                .andExpect(status().is3xxRedirection());
        assertThat(players.findByEmail(address)).get().extracting(PlayerPadel::getNivelJugador).isEqualTo(Nivel.C3);
    }
    @Test
    void webSignupRequiresPhoneEvenWhenTelegramIsPresent() throws Exception {
        when(captcha.verify(null)).thenReturn(true);
        var emailAddress = UUID.randomUUID() + "@gmail.com";
        mvc.perform(post("/players/registro").with(csrf())
                        .param("nombre", "Maria").param("apellido", "Garcia")
                        .param("email", emailAddress).param("nivelJugador", "C7")
                        .param("telegramUsername", "@test_player")
                        .param("password", "Fixture-Password1!").param("confirmPassword", "Fixture-Password1!"))
                .andExpect(view().name("registro"))
                .andExpect(model().attributeHasFieldErrorCode("registroRequest", "telefono", "registro.web.phone.required"));
        assertThat(players.existsByEmail(emailAddress)).isFalse();
    }

    @Test
    void webSignupWithPhoneAndNoTelegramCreatesAccount() throws Exception {
        when(captcha.verify(null)).thenReturn(true);
        var emailAddress = UUID.randomUUID() + "@gmail.com";
        mvc.perform(post("/players/registro").with(csrf())
                        .param("nombre", "Maria").param("apellido", "Garcia")
                        .param("email", emailAddress).param("nivelJugador", "C7")
                        .param("telefono", "+5491199994567")
                        .param("password", "Fixture-Password1!").param("confirmPassword", "Fixture-Password1!"))
                .andExpect(redirectedUrl("/?welcome=true"));
        assertThat(players.existsByEmail(emailAddress)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"011 15-6100-8899,AR,+5491161008899,LEFT", "8 (912) 555-11-99,RU,+79125551199,RIGHT", "+79125551201,AR,+79125551201,EITHER"})
    void webSignupReturnsToTournamentAndNormalizesPhone(String phone, String country, String normalized, PlayingSide side) throws Exception {
        when(captcha.verify(null)).thenReturn(true);
        var address = UUID.randomUUID() + "@gmail.com";
        mvc.perform(post("/players/registro").with(csrf())
                        .param("nombre", "Maria").param("apellido", "Garcia").param("email", address)
                        .param("nivelJugador", "C7").param("telefono", phone).param("phoneCountry", country)
                        .param("playingSide", side.name())
                        .param("tournamentId", "48").param("destination", "https://example.org/")
                        .param("password", "Fixture-Password1!").param("confirmPassword", "Fixture-Password1!"))
                .andExpect(redirectedUrl("/torneo/48#tournament-registration"));
        var saved = players.findByEmail(address).orElseThrow();
        assertThat(saved.getTelefono()).isEqualTo(normalized);
        assertThat(saved.getNivelJugador()).isEqualTo(Nivel.C7);
        assertThat(saved.getPlayingSide()).isEqualTo(side);
        assertThat(saved.getTelegramUsername()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "SIN_ESPECIFICAR"})
    void webSignupStillRequiresChosenLevel(String level) throws Exception {
        when(captcha.verify(null)).thenReturn(true);
        var address = UUID.randomUUID() + "@gmail.com";
        mvc.perform(post("/players/registro").with(csrf())
                        .param("nombre", "Maria").param("apellido", "Garcia").param("email", address)
                        .param("nivelJugador", level).param("telefono", "+79125551200").param("tournamentId", "48")
                        .param("password", "Fixture-Password1!").param("confirmPassword", "Fixture-Password1!"))
                .andExpect(view().name("registro"))
                .andExpect(model().attributeHasFieldErrorCode("registroRequest", "nivelJugador", "registro.web.level.required"))
                .andExpect(model().attribute("tournamentId", 48L));
        assertThat(players.existsByEmail(address)).isFalse();
    }

    @Test
    void webSignupErrorRetainsCountryAndTournamentButClearsSecrets() throws Exception {
        when(captcha.verify(null)).thenReturn(true);
        var address = UUID.randomUUID() + "@gmail.com";
        var result = mvc.perform(post("/players/registro").with(csrf())
                        .param("nombre", "Maria").param("apellido", "Garcia").param("email", address)
                        .param("nivelJugador", "C7").param("telefono", "123").param("phoneCountry", "RU")
                        .param("playingSide", "LEFT")
                        .param("tournamentId", "48")
                        .param("password", "Fixture-Password1!").param("confirmPassword", "Fixture-Password1!"))
                .andExpect(view().name("registro"))
                .andExpect(model().attributeHasFieldErrorCode("registroRequest", "telefono", "contact.validation.PHONE_TOO_SHORT"))
                .andExpect(model().attribute("tournamentId", 48L)).andReturn();
        var input = (RegistroRequestDto) result.getModelAndView().getModel().get("registroRequest");
        assertThat(input.getPhoneCountry()).isEqualTo("RU");
        assertThat(input.getTelefono()).isEqualTo("123");
        assertThat(input.getPlayingSide()).isEqualTo(PlayingSide.LEFT);
        assertThat(input.getPassword()).isNull();
        assertThat(input.getConfirmPassword()).isNull();
        assertThat(players.existsByEmail(address)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "0", "https://example.org", "99999999999999999999"})
    void signupIgnoresInvalidTournamentTargets(String target) throws Exception {
        when(captcha.verify(null)).thenReturn(true);
        mvc.perform(get("/players/registro").param("tournamentId", target))
                .andExpect(model().attributeDoesNotExist("tournamentId"));
        mvc.perform(post("/players/registro").with(csrf())
                        .param("nombre", "Maria").param("apellido", "Garcia").param("email", UUID.randomUUID() + "@gmail.com")
                        .param("nivelJugador", "C7").param("telefono", "+79125551200").param("tournamentId", target)
                        .param("password", "Fixture-Password1!").param("confirmPassword", "Fixture-Password1!"))
                .andExpect(redirectedUrl("/?welcome=true"));
    }

    @Test void realLoginSessionRotationProfileRefreshAndLogout() throws Exception {
        var p=player(); var before=new MockHttpSession(); String old=before.getId();
        var login=mvc.perform(post("/login").session(before).with(req -> { req.setRequestedSessionId(old); req.setRequestedSessionIdValid(true); return req; }).with(csrf()).accept("application/json")
                .param("username",p.getEmail()).param("password","secret-password").param("remember-me","true")
                .param("destination","/torneo/42#tournament-registration"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.session.authenticated").value(true))
                .andExpect(jsonPath("$.destination").value("/torneo/42#tournament-registration")).andReturn();
        var session=(MockHttpSession)login.getRequest().getSession(false);
        assertThat(session.getId()).isNotEqualTo(old);
        assertThat(login.getResponse().getCookie("remember-me")).isNotNull();
        mvc.perform(put("/api/players/me").session(session).with(csrf()).contentType("application/json").content(update(p)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("Changed"));
        mvc.perform(get("/api/players/me").session(session))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id").value(p.getId()))
                .andExpect(jsonPath("$.nombre").value("Changed"));
        mvc.perform(get("/api/auth/session").session(session)).andExpect(jsonPath("$.fullName").value("Changed Garcia"));
        mvc.perform(post("/logout").session(session).with(csrf()).accept("application/json"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("LOGGED_OUT"));
    }
    @Test
    void activeOwnerTakesPrecedenceOverPlayerWithSameEmail() throws Exception {
        var player = player();
        var owner = owners.saveAndFlush(Owner.builder().email(player.getEmail())
                .password(encoder.encode("owner-password")).firstName("Owner").lastName("Fixture").build());

        var login = mvc.perform(post("/login").with(csrf()).accept("application/json")
                        .param("username", player.getEmail()).param("password", "owner-password"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.session.userType").value("OWNER"))
                .andExpect(jsonPath("$.session.id").value(owner.getId())).andReturn();
        var security = (SecurityContext) login.getRequest().getSession(false).getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertThat(security.getAuthentication().getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .contains("ROLE_ORGANIZER");
        mvc.perform(post("/login").with(csrf()).accept("application/json")
                        .param("username", player.getEmail()).param("password", "secret-password"))
                .andExpect(status().isUnauthorized());

        owner.setIsActive(false);
        owners.saveAndFlush(owner);
        mvc.perform(post("/login").with(csrf()).accept("application/json")
                        .param("username", player.getEmail()).param("password", "secret-password"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.session.userType").value("PLAYER"))
                .andExpect(jsonPath("$.session.id").value(player.getId()));
    }

    @Test
    void upgradesExistingPlayerSessionAndRetainsAuthorities() throws Exception {
        var player = player();
        var legacy = BeanUtils.instantiateClass(com.padle.core.padelcoreservice.model.PlayerPadel.class);
        ReflectionTestUtils.setField(legacy, "id", player.getId());
        ReflectionTestUtils.setField(legacy, "email", player.getEmail());
        var previous = UsernamePasswordAuthenticationToken.authenticated(legacy, null, List.of(
                new SimpleGrantedAuthority("ROLE_PLAYER"), new SimpleGrantedAuthority("FACTOR_PASSWORD")));
        var session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(previous));

        mvc.perform(get("/api/auth/session").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(player.getId()))
                .andExpect(jsonPath("$.userType").value("PLAYER"));

        var security = (SecurityContext) session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertThat(security.getAuthentication().getPrincipal()).isInstanceOf(PlayerPrincipal.class);
        assertThat(security.getAuthentication().getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_PLAYER", "FACTOR_PASSWORD");
    }

    @Test
    void directoryKeepsPaginationAndRepeatedSortInTheLegacyJson() throws Exception {
        player();
        var newest = player();
        var owner = owners.saveAndFlush(Owner.builder().email(UUID.randomUUID() + "@example.com")
                .password("unused-password").role(OwnerRole.SUPER_ADMIN)
                .firstName("Test").lastName("Owner").isActive(true).build());
        var count = players.count();

        mvc.perform(get("/players/api").with(user(owner)).param("size", "1")
                        .param("sort", "id,desc", "nombre,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(newest.getId()))
                .andExpect(jsonPath("$.content[0].nombreCompleto").value(newest.getNombreCompleto()))
                .andExpect(jsonPath("$.pageable.pageNumber").value(0))
                .andExpect(jsonPath("$.pageable.pageSize").value(1))
                .andExpect(jsonPath("$.pageable.sort.sorted").value(true))
                .andExpect(jsonPath("$.totalElements").value(count))
                .andExpect(jsonPath("$.totalPages").value(count))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(false));

        mvc.perform(get("/players/api").with(user(owner)).param("size", "1")
                        .param("page", Long.toString(count)).param("sort", "id,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0L))
                .andExpect(jsonPath("$.pageable.offset").value(count))
                .andExpect(jsonPath("$.totalElements").value(count))
                .andExpect(jsonPath("$.numberOfElements").value(0))
                .andExpect(jsonPath("$.last").value(true))
                .andExpect(jsonPath("$.empty").value(true));
    }

    @Test
    void updatingGuestEmailInLegacyProfileKeepsCurrentSession() throws Exception {
        var guest = player();
        guest.setEmail(UUID.randomUUID() + "@1padel.guest");
        players.saveAndFlush(guest);
        var login = mvc.perform(post("/login").with(csrf()).accept("application/json")
                        .param("username", guest.getEmail()).param("password", "secret-password"))
                .andExpect(status().isOk()).andReturn();
        var session = (MockHttpSession) login.getRequest().getSession(false);
        String email = UUID.randomUUID() + "@example.com";

        mvc.perform(post("/perfil/actualizar").session(session).with(csrf())
                        .param("email", email).param("nivelJugador", "C7"))
                .andExpect(redirectedUrl("/perfil"))
                .andExpect(flash().attributeExists("successMessage"));
        mvc.perform(get("/api/auth/session").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(guest.getId()))
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void legacyProfileFormBindsOnlyToCurrentPlayerAndChecksCsrfAndPassword() throws Exception {
        var current = player();
        var other = player();
        String path = "/perfil/actualizar";

        mvc.perform(post(path).with(playerUser(current))
                        .param("nombre", "Changed").param("nivelJugador", "C6"))
                .andExpect(redirectedUrl("/error/403"));
        var owner = Owner.builder().id(current.getId()).email("owner@example.test").build();
        mvc.perform(post(path).with(user(owner)).with(csrf())
                        .param("nombre", "Changed").param("nivelJugador", "C6"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeCount(0));
        mvc.perform(post(path).with(playerUser(current)).with(csrf())
                        .param("nombre", "Changed").param("nivelJugador", "C6")
                        .param("currentPassword", "wrong").param("newPassword", "another-secret")
                        .param("confirmPassword", "another-secret"))
                .andExpect(redirectedUrl("/perfil"))
                .andExpect(flash().attribute("errorMessage", "La contraseña actual es incorrecta"));
        assertThat(players.findById(current.getId()).orElseThrow().getNombre()).isEqualTo("Maria");
        assertThat(players.findNivelById(current.getId())).contains(Nivel.C7);

        mvc.perform(post(path).with(playerUser(current)).with(csrf())
                        .param("playerId", other.getId().toString()).param("nombre", "Changed")
                        .param("nivelJugador", "C6"))
                .andExpect(redirectedUrl("/perfil"))
                .andExpect(flash().attributeExists("successMessage"));
        assertThat(players.findById(current.getId()).orElseThrow().getNombre()).isEqualTo("Changed");
        assertThat(players.findNivelById(current.getId())).contains(Nivel.C6);
        assertThat(players.findById(other.getId()).orElseThrow().getNombre()).isEqualTo("Maria");
    }

    @Test void failedLoginAndCsrfAreJsonAndLocalized() throws Exception {
        mvc.perform(post("/login").with(csrf()).accept("application/json").param("lang","ru")
                .param("username","missing@gmail.com").param("password","wrong"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_INVALID"))
                .andExpect(jsonPath("$.detail").value("Неверная почта или пароль."));
        mvc.perform(post("/login").accept("application/json"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }
    @Test void anonymousAndOwnerCannotReadPlayerWithSameId() throws Exception {
        var p=player();
        mvc.perform(get("/api/players/me")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
        var owner=Owner.builder().id(p.getId()).email("owner@example.test").build();
        mvc.perform(get("/api/players/me").with(user(owner))).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PLAYER_REQUIRED"));
    }
    @Test void inactivePlayerKeepsPrivateProfileError() throws Exception {
        var p = player();
        var authenticated = playerUser(p);
        p.setActivo(false);
        players.saveAndFlush(p);

        mvc.perform(get("/api/players/me").with(authenticated))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
    }

    @Test void googlePrincipalCanReadOwnProfileWithoutKnownPassword() throws Exception {
        var player = player();
        var originalHash = player.getPasswordHash();
        player.setEmailConfirmado(false);
        player.setProvider("facebook");
        var login = oauthUsers.createOrUpdateUser(player.getEmail(), "Другое", "Имя", "google");
        var oauth = new OAuth2PlayerPrincipal(mock(OAuth2User.class), PlayerPrincipalMapper.INSTANCE.toPrincipal(login));
        var auth = new UsernamePasswordAuthenticationToken(oauth, null, oauth.getAuthorities());

        assertThat(login.profile().id()).isEqualTo(player.getId());
        assertThat(login.profile().nombre()).isEqualTo("Maria");
        assertThat(login.profile().oauth2User()).isTrue();
        assertThat(login.profile().emailConfirmado()).isTrue();
        assertThat(login.profile().fechaConfirmacionEmail()).isNotNull();
        assertThat(login.passwordHash()).isEqualTo(originalHash);
        assertThat(player.getProvider()).isEqualTo("facebook");
        mvc.perform(get("/api/players/me").with(authentication(auth))).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(player.getId()));
        mvc.perform(get("/api/auth/session").with(authentication(auth))).andExpect(status().isOk()).andExpect(jsonPath("$.authenticated").value(true));
        mvc.perform(get("/api/auth/me").with(authentication(auth))).andExpect(status().isUnauthorized());
    }

    @Test
    void firstGoogleLoginCreatesAnActiveProfileWithUnspecifiedLevel() {
        var address = UUID.randomUUID() + "@gmail.com";
        var login = oauthUsers.createOrUpdateUser(address, "Maria", "Garcia", "google");

        var player = players.findByEmail(address).orElseThrow();
        assertThat(login.profile().id()).isEqualTo(player.getId());
        assertThat(login.profile().nivelJugador()).isEqualTo(Nivel.SIN_ESPECIFICAR);
        assertThat(login.profile().activo()).isTrue();
        assertThat(login.profile().emailConfirmado()).isTrue();
        assertThat(login.profile().oauth2User()).isTrue();
        assertThat(player.getProvider()).isEqualTo("google");
        assertThat(player.getPasswordChangedAt()).isNotNull();
        assertThat(login.passwordHash()).isNotBlank();
    }
    @ParameterizedTest
    @ValueSource(strings = {"C6", "С6"})
    void savesPlayingLevelForGooglePlayerWithoutChangingOtherProfileFields(String level) throws Exception {
        var player = player();
        player.setNivelJugador(Nivel.SIN_ESPECIFICAR);
        players.saveAndFlush(player);
        var oauth = oauthPrincipal(mock(OAuth2User.class), player);
        var auth = new UsernamePasswordAuthenticationToken(oauth, null, oauth.getAuthorities());

        mvc.perform(patch("/api/players/me/level").with(authentication(auth)).with(csrf())
                        .contentType("application/json").content("{\"nivelJugador\":\"" + level + "\"}"))
                .andExpect(status().isNoContent());

        assertThat(players.findNivelById(player.getId())).contains(Nivel.C6);
        assertThat(players.findByEmail(player.getEmail())).isPresent();
    }

    @Test
    void rejectsMissingCsrfAndNonPlayerLevelsWithoutChangingProfile() throws Exception {
        var player = player();

        mvc.perform(patch("/api/players/me/level").with(playerUser(player))
                        .contentType("application/json").content("{\"nivelJugador\":\"C6\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/players/me/level").with(playerUser(player)).with(csrf())
                        .contentType("application/json").content("{\"nivelJugador\":\"SIN_ESPECIFICAR\"}"))
                .andExpect(status().isUnprocessableEntity());

        assertThat(players.findNivelById(player.getId())).contains(Nivel.C7);
    }

    @Test void invalidProfileAndPasswordDoNotPartiallyMutatePlayer() throws Exception {
        var p=player();
        mvc.perform(put("/api/players/me").with(playerUser(p)).with(csrf()).contentType("application/json")
                .content(update(p).replace(p.getTelegramUsername(),"")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.fieldErrors[0].code").value("CONTACT_REQUIRED"));
        assertThat(players.findById(p.getId()).orElseThrow().getNombre()).isEqualTo("Maria");
        mvc.perform(post("/api/players/me/password").with(playerUser(p)).with(csrf()).contentType("application/json")
                .content("{\"currentPassword\":\"wrong\",\"newPassword\":\"another-secret\",\"confirmPassword\":\"another-secret\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.fieldErrors[0].code").value("CURRENT_PASSWORD_INVALID"));
    }
    @Test void validPasswordChangeUsesCurrentPassword() throws Exception {
        var p=player();
        mvc.perform(post("/api/players/me/password").with(playerUser(p)).with(csrf()).contentType("application/json")
                .content("{\"currentPassword\":\"secret-password\",\"newPassword\":\"another-secret\",\"confirmPassword\":\"another-secret\"}"))
                .andExpect(status().isOk());
        assertThat(encoder.matches("another-secret",players.findById(p.getId()).orElseThrow().getPasswordHash())).isTrue();
    }
    private String registration(String email) {
        return "{\"nombre\":\"Maria\",\"apellido\":\"Garcia\",\"email\":\""+email+"\",\"telegramUsername\":\"@player_"+UUID.randomUUID().toString().substring(0,8)+"\",\"password\":\"secret-password\",\"confirmPassword\":\"secret-password\",\"nivelJugador\":\"C7\"}";
    }
    @Test void registrationValidationAndDuplicateHaveStableFieldsWithoutSecrets() throws Exception {
        when(captcha.verify(any())).thenReturn(true);
        var p=player();
        mvc.perform(post("/api/players/registro").with(csrf()).contentType("application/json").content(registration(p.getEmail())))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[0].code").value("EMAIL_DUPLICATE"));
        mvc.perform(post("/api/players/registro").with(csrf()).contentType("application/json").content("{}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.fieldErrors[0].field").exists());
    }
    @Test void anonymousRegistrationAcceptsTelegramOnlyAndAutomaticallyConfirmsEmail() throws Exception {
        when(captcha.verify(any())).thenReturn(true); String email=UUID.randomUUID()+"@gmail.com";
        mvc.perform(post("/api/players/registro").with(csrf()).contentType("application/json").content(registration(email)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("REGISTERED"));
        assertThat(players.findByEmail(email).orElseThrow().isEmailConfirmado()).isTrue();
    }
    @Test void honeypotAndCaptchaPreventCreation() throws Exception {
        var email=UUID.randomUUID()+"@gmail.com";
        mvc.perform(post("/api/players/registro").with(csrf()).contentType("application/json").content(registration(email)))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.fieldErrors[0].code").value("CAPTCHA_INVALID"));
        assertThat(players.existsByEmail(email)).isFalse();
    }
    @Test void resetRequestDoesNotEnumerateEmailsAndTokenIsSingleUse() throws Exception {
        var p=player();
        for(String address: java.util.List.of(p.getEmail(),"unknown@gmail.com")) {
            mvc.perform(post("/api/password-reset/request").with(csrf()).contentType("application/json").content("{\"email\":\""+address+"\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("RESET_REQUESTED"));
        }
        var token=tokens.save(PasswordResetToken.builder().token(UUID.randomUUID().toString()).playerId(p.getId())
                .expiryDate(LocalDateTime.now().plusHours(1)).used(false).build());
        mvc.perform(get("/api/password-reset/validate").param("token", token.getToken()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(true));
        String body="{\"token\":\""+token.getToken()+"\",\"newPassword\":\"another-secret\",\"confirmPassword\":\"another-secret\",\"destination\":\"//evil.test\"}";
        mvc.perform(post("/api/password-reset/confirm").with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.destination").value("/login"));
        mvc.perform(post("/api/password-reset/confirm").with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.fieldErrors[0].code").value("RESET_TOKEN_INVALID"));
    }
    @Test void invalidTokenAndPublicConfigAreSafe() throws Exception {
        mvc.perform(get("/api/password-reset/validate").param("token","unknown"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(false));
        mvc.perform(get("/api/public/config").param("lang","en"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.googleEnabled").value(false))
                .andExpect(jsonPath("$.locale").value("en")).andExpect(jsonPath("$.secretKey").doesNotExist());
    }
}
