package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.padelcoreservice.service.TournamentNotificationService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

@EnabledIfSystemProperty(named = "browser.qa", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "app.scheduling.enabled=false", "recaptcha.enabled=false",
        "app.security.whitelisted-ips=127.0.0.1",
        "spring.datasource.url=${TV_QA_DB_URL:jdbc:postgresql://${BROWSER_QA_DB_HOST:localhost}:5432/padel_browser_qa}",
        "spring.datasource.username=${TV_QA_DB_USER:epadel_user}", "spring.datasource.password=${TV_QA_DB_PASSWORD:test}",
        "app.auth.google-enabled=false", "telegram.enabled=false", "telegram.players.enabled=false",
        "app.analytics.meta.enabled=false", "app.analytics.ga4-id=", "app.analytics.clarity-id=",
        "disposable-email-domains.checkers.daily-updated-domains=false", "disposable-email-domains.checkers.reload.enabled=false",
        "spring.mail.username=", "spring.mail.password=", "recaptcha.site-key=test", "recaptcha.secret-key=test",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test"
})
class TelevisionBrowserTest {
    @LocalServerPort int port;
    @Autowired TelevisionFixtures fixtures;
    @Autowired RoundRobinHelpFixtures accounts;
    @Autowired TeamPlayoffService service;
    @Autowired AmericanoMatchRepository matches;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ObjectMapper json;
    @MockitoBean EmailService email;
    @MockitoBean TournamentNotificationService notifications;

    record Example(long event, int pairs, long source, long draft, long qualification, long qualificationMatch) {}
    record Suite(String baseUrl, String email, String password, long pending, List<Example> cases) {}

    @Test
    void televisionUpdatesAndRemoteControlsForTwelveFifteenAndSixteenTeams() throws Exception {
        String password = "TV-isolated-browser-only!";
        var suite = new TransactionTemplate(transactions).execute(status -> {
            var owner = accounts.owner(OwnerRole.SUPER_ADMIN, password);
            var cases = List.of(12, 15, 16).stream().map(count -> {
                var event = fixtures.playoff(owner, count);
                var active = matches.findByTournamentIdAndPlayoffStage(event.getId(), PlayoffStage.ROUND_OF_16).stream()
                        .filter(match -> match.getCourtNumber() != null && !match.isCompleted()).toList();
                var qualification = fixtures.qualification(owner, count);
                var teams = service.getTeams(qualification.getId());
                var first = service.createQualificationMatch(qualification.getId(), teams.get(0).getId(), teams.get(1).getId(), 1);
                service.createQualificationMatch(qualification.getId(), teams.get(2).getId(), teams.get(3).getId(), 2);
                service.createQualificationMatch(qualification.getId(), teams.get(4).getId(), teams.get(5).getId(), 3);
                service.queueQualificationMatch(qualification.getId(), teams.get(6).getId(), teams.get(7).getId());
                return new Example(event.getId(), count, active.get(0).getId(), active.get(1).getId(), qualification.getId(), first.getId());
            }).toList();
            return new Suite("http://127.0.0.1:" + port, owner.getEmail(), password, fixtures.empty(owner).getId(), cases);
        });
        var input = Files.createTempFile("television-qa-", ".json");
        Files.setPosixFilePermissions(input, PosixFilePermissions.fromString("rw-------"));
        Files.writeString(input, json.writeValueAsString(suite));
        var export = System.getProperty("tv.qa.fixture-export", "");
        if (!export.isBlank()) {
            var path = Path.of(export);
            Files.writeString(path, json.writeValueAsString(suite));
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
        }
        var output = Path.of("target/television-qa");
        Files.createDirectories(output);
        try {
            var process = new ProcessBuilder("node", "tests/browser/television.browser.mjs", input.toString())
                    .redirectErrorStream(true).redirectOutput(output.resolve("browser.log").toFile()).start();
            boolean finished = process.waitFor(360, TimeUnit.SECONDS);
            if (!finished) process.destroyForcibly();
            assertThat(finished).as("Браузерная проверка TV завершилась вовремя").isTrue();
            assertThat(process.exitValue()).as(Files.readString(output.resolve("browser.log"))).isZero();
            new TransactionTemplate(transactions).executeWithoutResult(status -> suite.cases().forEach(example -> {
                var draft = matches.findById(example.draft()).orElseThrow();
                assertThat(draft.isCompleted()).isFalse();
                assertThat(draft.getTeam1Games()).isNull();
                assertThat(draft.getTeam2Games()).isNull();
                var result = matches.findById(example.source()).orElseThrow();
                assertThat(result.getTeam1Games()).isEqualTo(6);
                assertThat(result.getTeam2Games()).isEqualTo(2);
            }));
            verifyNoInteractions(email, notifications);
        } finally { Files.deleteIfExists(input); }
    }
}
