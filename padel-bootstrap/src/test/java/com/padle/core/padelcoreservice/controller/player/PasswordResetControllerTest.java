package com.padle.core.padelcoreservice.controller.player;

import com.padle.core.application.tournament.Nivel;
import com.padle.core.persistence.identity.PasswordResetToken;
import com.padle.core.persistence.identity.PasswordResetTokenRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// GET /recuperar-password с невалидным/просроченным/использованным токеном редиректит
// на /login?error=reset_expired, а не отдаёт view "error" (такого шаблона на корневом
// уровне нет — TemplateInputException / 500).
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.mail.username=test@example.com",
        "spring.mail.password=test-password",
        "spring.security.oauth2.client.registration.google.client-id=test-client-id",
        "spring.security.oauth2.client.registration.google.client-secret=test-client-secret",
        "recaptcha.site-key=test-site-key",
        "recaptcha.secret-key=test-secret-key",
})
@Transactional
class PasswordResetControllerTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private PasswordResetTokenRepository tokenRepository;
    @Autowired
    private PlayerRepository playerRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private PlayerPadel createPlayer() {
        return playerRepository.save(PlayerPadel.builder()
                .nombre("Test")
                .apellido("Reset")
                .email("reset-ctrl-" + UUID.randomUUID() + "@example.com")
                .passwordHash(passwordEncoder.encode("oldPass123"))
                .activo(true)
                .emailConfirmado(true)
                .oauth2User(false)
                .preferredLocale("es")
                .nivelJugador(Nivel.C9)
                .build());
    }

    // POST восстановления используют общую квоту REGISTER: три запроса в минуту на IP.

    @Test
    void tokenInexistente_redirigeALoginConResetExpired_sinError500() throws Exception {
        mockMvc.perform(get("/recuperar-password")
                        .param("token", "no-existe")
                        .header("X-Forwarded-For", "10.0.0.1"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrlPattern("http://**/login?error=reset_expired"));
    }

    @Test
    void tokenExpirado_redirigeALoginConResetExpired() throws Exception {
        PlayerPadel player = createPlayer();
        PasswordResetToken expired = tokenRepository.save(PasswordResetToken.builder()
                .token(UUID.randomUUID().toString())
                .playerId(player.getId())
                .expiryDate(LocalDateTime.now().minusMinutes(1))
                .used(false)
                .build());

        mockMvc.perform(get("/recuperar-password")
                        .param("token", expired.getToken())
                        .header("X-Forwarded-For", "10.0.0.2"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrlPattern("http://**/login?error=reset_expired"));
    }

    @Test
    void tokenYaUtilizado_redirigeALoginConResetExpired() throws Exception {
        PlayerPadel player = createPlayer();
        PasswordResetToken used = tokenRepository.save(PasswordResetToken.builder()
                .token(UUID.randomUUID().toString())
                .playerId(player.getId())
                .expiryDate(LocalDateTime.now().plusHours(1))
                .used(true)
                .build());

        mockMvc.perform(get("/recuperar-password")
                        .param("token", used.getToken())
                        .header("X-Forwarded-For", "10.0.0.3"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrlPattern("http://**/login?error=reset_expired"));
    }

    @Test
    void tokenValido_redirigeAHomeConToken() throws Exception {
        PasswordResetToken valid = createValidToken();

        mockMvc.perform(get("/recuperar-password")
                        .param("token", valid.getToken())
                        .header("X-Forwarded-For", "10.0.0.4"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(redirectedUrlPattern("http://**/?token=" + valid.getToken()));
    }

    @Test
    void tokenValido_conservaDestinoLocal_yOmiteDestinoExterno() throws Exception {
        PasswordResetToken valid = createValidToken();

        mockMvc.perform(get("/recuperar-password")
                        .param("token", valid.getToken())
                        .param("destination", "/perfil?lang=es")
                        .header("X-Forwarded-For", "10.0.0.5"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrlPattern("http://**/?token=" + valid.getToken() + "&destination=%2Fperfil%3Flang%3Des"));

        mockMvc.perform(get("/recuperar-password")
                        .param("token", valid.getToken())
                        .param("destination", "https://example.test/perfil")
                        .header("X-Forwarded-For", "10.0.0.5"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrlPattern("http://**/?token=" + valid.getToken()));
    }

    @Test
    void solicitar_emailDesconocido_respuestaGenerica() throws Exception {
        mockMvc.perform(post("/recuperar-password/solicitar").with(csrf())
                        .header("X-Forwarded-For", "10.0.0.6")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"unknown-reset@example.com"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Si el email existe, recibirás instrucciones para recuperar tu contraseña"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/solicitar", "/confirmar"})
    void post_sinCsrf_redirigeAError(String path) throws Exception {
        mockMvc.perform(post("/recuperar-password" + path)
                        .header("X-Forwarded-For", "10.0.0.7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrlPattern("http://**/error/403"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "email-invalido"})
    void solicitar_emailInvalido_solicitudIncorrecta(String email) throws Exception {
        mockMvc.perform(post("/recuperar-password/solicitar").with(csrf())
                        .header("X-Forwarded-For", "10.0.0.8")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s"}
                                """.formatted(email)))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @CsvSource({
            "'',     new-pass, new-pass, 10.0.0.9",
            "prueba, short,    short,    10.0.0.9",
            "prueba, '      ', '      ', 10.0.0.9",
            "prueba, new-pass, '',       10.0.0.12"
    })
    void confirmar_camposInvalidos_solicitudIncorrecta(String token, String password, String confirmation, String ip)
            throws Exception {
        mockMvc.perform(post("/recuperar-password/confirmar").with(csrf())
                        .header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","newPassword":"%s","confirmPassword":"%s"}
                                """.formatted(token, password, confirmation)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void confirmar_tokenValidoSoloSeAceptaUnaVez() throws Exception {
        PasswordResetToken valid = createValidToken();
        String body = """
                {"token":"%s","newPassword":"new123","confirmPassword":"new123"}
                """.formatted(valid.getToken());

        mockMvc.perform(post("/recuperar-password/confirmar").with(csrf())
                        .header("X-Forwarded-For", "10.0.0.10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Contraseña actualizada correctamente"));

        mockMvc.perform(post("/recuperar-password/confirmar").with(csrf())
                        .header("X-Forwarded-For", "10.0.0.10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Error al actualizar la contraseña. El enlace puede haber expirado"));
    }

    @Test
    void recuperarPassword_respetaLimiteDeFrecuencia() throws Exception {
        String body = """
                {"email":"unknown-reset@example.com"}
                """;
        for (int attempt = 0; attempt < 3; attempt++) {
            mockMvc.perform(post("/recuperar-password/solicitar").with(csrf())
                            .header("X-Forwarded-For", "10.0.0.11")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(post("/recuperar-password/solicitar").with(csrf())
                        .header("X-Forwarded-For", "10.0.0.11")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    private PasswordResetToken createValidToken() {
        return tokenRepository.save(PasswordResetToken.builder()
                .token(UUID.randomUUID().toString())
                .playerId(createPlayer().getId())
                .expiryDate(LocalDateTime.now().plusHours(1))
                .used(false)
                .build());
    }
}
