package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.security.oauth2.PendingPlayerName;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.bind.annotation.GetMapping;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "browser.qa", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "app.scheduling.enabled=false", "recaptcha.enabled=false",
        "app.security.whitelisted-ips=127.0.0.1", "app.auth.google-enabled=false", "app.players.latin-names.enabled=true",
        "spring.datasource.url=jdbc:postgresql://${BROWSER_QA_DB_HOST:localhost}:5432/padel_browser_qa",
        "spring.datasource.username=epadel_user", "spring.datasource.password=test",
        "telegram.enabled=false", "telegram.players.enabled=false", "app.analytics.meta.enabled=false",
        "app.analytics.ga4-id=", "app.analytics.clarity-id=",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false", "spring.mail.username=", "spring.mail.password="
})
@Import(PlayerNamesBrowserTest.Fixtures.class)
class PlayerNamesBrowserTest {
    @LocalServerPort int port;
    @Autowired PlayerRepository players;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;
    @MockitoBean EmailService mail;

    record Fixture(String baseUrl, String email, String password) {}

    @Test
    void namesAreValidatedOnDesktopAndPhoneWithoutLosingOldProfiles() throws Exception {
        var password = "Fixture-name1!";
        var player = players.saveAndFlush(PlayerPadel.builder().nombre("Иван").apellido("Иванов")
                .email(UUID.randomUUID() + "@gmail.com").passwordHash(passwords.encode(password))
                .nivelJugador(Nivel.C7).activo(true).emailConfirmado(true).preferredLocale("ru").build());
        var directory = Files.createTempDirectory("padel-names-browser-");
        var input = directory.resolve("fixture.json");
        var output = Path.of("target/player-names-browser-qa");
        Files.createDirectories(output);
        Files.writeString(input, json.writeValueAsString(new Fixture("http://127.0.0.1:" + port, player.getEmail(), password)));
        try {
            var process = new ProcessBuilder("node", "tests/browser/player-names.browser.mjs", input.toString())
                    .redirectErrorStream(true).redirectOutput(output.resolve("browser.log").toFile()).start();
            var completed = process.waitFor(240, TimeUnit.SECONDS);
            if (!completed) process.destroyForcibly();
            assertThat(completed).isTrue();
            assertThat(process.exitValue()).as(Files.readString(output.resolve("browser.log"))).isZero();
            assertThat(players.findById(player.getId()).orElseThrow().getNombre()).isEqualTo("Иван");
        } finally {
            Files.deleteIfExists(input);
            Files.deleteIfExists(directory);
        }
    }

    @TestConfiguration
    static class Fixtures {
        @Bean PendingFixture pendingFixture() { return new PendingFixture(); }
    }

    // Только тестовый контекст: воспроизводит результат Google, не обращаясь к провайдеру.
    @Controller
    @org.springframework.boot.test.context.TestComponent
    static class PendingFixture {
        @GetMapping("/players/name-fixture")
        String pending(HttpServletRequest request, HttpServletResponse response) {
            var pending = new PendingPlayerName(UUID.randomUUID() + "@gmail.com", "google", "Иван", "Иванов", Instant.now());
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new OAuth2AuthenticationToken(pending, pending.getAuthorities(), "google"));
            SecurityContextHolder.setContext(context);
            new HttpSessionSecurityContextRepository().saveContext(context, request, response);
            return "redirect:/players/oauth2/name";
        }
    }
}
