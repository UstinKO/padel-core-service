package com.padle.core.padelcoreservice.security;

import com.padle.core.application.identity.OwnerAccount.Role;
import com.padle.core.persistence.identity.OwnerEntity;
import com.padle.core.persistence.identity.OwnerRepository;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.padelcoreservice.service.TournamentNotificationService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "session.soak.qa", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "app.security.persistent-web-sessions=true",
        "app.scheduling.enabled=false", "app.security.whitelisted-ips=127.0.0.1",
        "recaptcha.enabled=false", "telegram.enabled=false", "telegram.players.enabled=false",
        "app.analytics.ga4-id=", "app.analytics.clarity-id=", "app.analytics.meta.enabled=false",
        "spring.mail.username=", "spring.mail.password=",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false"
})
class AdminSessionSoakTest {
    @LocalServerPort int port;
    @Autowired OwnerRepository owners;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;
    @Value("${spring.datasource.url}") String databaseUrl;
    @MockitoBean EmailService email;
    @MockitoBean TournamentNotificationService notifications;

    record Account(String email, String role) {}
    record Fixture(String baseUrl, String password, List<Account> accounts) {}

    @Test
    void fourRolesStayAuthenticatedForFiveRealHoursIncludingOneHourIdle() throws Exception {
        assertThat(databaseUrl).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/admin_session_soak");
        var password = "Session-soak-" + UUID.randomUUID();
        var accounts = Arrays.stream(Role.values()).map(role -> {
            var address = "qa-session-soak-" + UUID.randomUUID() + "@example.test";
            owners.saveAndFlush(OwnerEntity.builder().email(address).password(passwords.encode(password))
                    .firstName("QA").lastName("Session").role(role).isActive(true).build());
            return new Account(address, role.name());
        }).toList();
        var revisionProcess = new ProcessBuilder("git", "rev-parse", "HEAD").start();
        var revision = new String(revisionProcess.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
        assertThat(revisionProcess.waitFor()).isZero();
        var output = Path.of("target/admin-session-soak");
        Files.createDirectories(output);
        var input = Files.createTempFile("admin-session-soak-", ".json");
        try {
            Files.writeString(input, json.writeValueAsString(new Fixture("http://127.0.0.1:" + port, password, accounts)));
            var process = new ProcessBuilder("python3", "tests/admin-session-soak.py", "--fixture", input.toString(),
                    "--report", output.resolve("report.json").toString(), "--hours", "5", "--revision", revision)
                    .redirectErrorStream(true).redirectOutput(output.resolve("runner.log").toFile()).start();
            var completed = process.waitFor(310, TimeUnit.MINUTES);
            if (!completed) process.destroyForcibly();
            assertThat(completed).as("Непрерывный пятичасовой прогон завершился вовремя").isTrue();
            assertThat(process.exitValue()).as(Files.readString(output.resolve("runner.log"))).isZero();
            var report = json.readTree(Files.readString(output.resolve("report.json")));
            assertThat(report.path("status").asText()).isEqualTo("passed");
            assertThat(report.path("elapsedSeconds").asInt()).isGreaterThanOrEqualTo(18000);
        } finally {
            Files.deleteIfExists(input);
        }
    }
}
