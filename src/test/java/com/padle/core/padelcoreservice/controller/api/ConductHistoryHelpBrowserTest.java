package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.TournamentNotificationService;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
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
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

@EnabledIfSystemProperty(named = "browser.qa", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "server.servlet.session.cookie.name=HISTORYHELPSESSION",
        "spring.datasource.url=${DB_URL:jdbc:postgresql://${BROWSER_QA_DB_HOST:localhost}:5432/padel_browser_qa}",
        "spring.datasource.username=${DB_USERNAME:epadel_user}", "spring.datasource.password=${DB_PASSWORD:test}",
        "spring.mail.username=test@example.test", "spring.mail.password=test", "recaptcha.enabled=false",
        "spring.security.oauth2.client.registration.google.client-id=test", "spring.security.oauth2.client.registration.google.client-secret=test",
        "recaptcha.site-key=test", "recaptcha.secret-key=test", "app.scheduling.enabled=false", "telegram.enabled=false",
        "telegram.players.enabled=false", "telegram.players.automatic-enabled=false", "logging.loki.enabled=false",
        "app.analytics.meta.enabled=false", "app.analytics.ga4-id=", "app.analytics.clarity-id=", "app.auth.google-enabled=false",
        "app.security.whitelisted-ips=127.0.0.1", "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false"
})
class ConductHistoryHelpBrowserTest {
    @LocalServerPort int port;
    @Autowired ConductHistoryHelpFixtures fixtures;
    @Autowired TournamentConductHistory history;
    @Autowired KingOfCourtService kings;
    @Autowired PlayerRepository players;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ObjectMapper json;
    @MockitoBean EmailService email;
    @MockitoBean TournamentNotificationService notifications;

    record Account(String email, String role, ConductHistoryHelpFixtures.Event ready,
                   ConductHistoryHelpFixtures.Event blocked, ConductHistoryHelpFixtures.Event cancelled, long empty, long roundRobin) {}
    record Fixture(String baseUrl, String password, List<Account> accounts) {}

    @Test
    void helpDoesNotRestoreOrDiscardDraftsAndExistingRestoreStillWorks() throws Exception {
        String password = "History-help-QA-only!";
        var accounts = new TransactionTemplate(transactions).execute(status ->
                List.of(OwnerRole.SUPER_ADMIN, OwnerRole.ADMIN, OwnerRole.ORGANIZER, OwnerRole.CLUB_ADMIN).stream()
                        .map(role -> fixtures.account(role, password)).toList());
        assertThat(accounts).isNotNull();
        var data = new Fixture("http://127.0.0.1:" + port, password, accounts.stream().map(a ->
                new Account(a.owner().getEmail(), a.owner().getRole().name(), a.ready(), a.blocked(), a.cancelled(), a.empty(), a.roundRobin())).toList());
        long playersBefore = players.count();
        var input = Files.createTempFile("history-help-browser-", ".json");
        var output = Path.of("target/conduct-history-help-qa");
        Files.createDirectories(output);
        Files.writeString(input, json.writeValueAsString(data));
        try {
            var process = new ProcessBuilder("node", "tests/browser/conduct-history-help.browser.mjs", input.toString())
                    .redirectErrorStream(true).redirectOutput(output.resolve("browser.log").toFile()).start();
            boolean completed = process.waitFor(600, TimeUnit.SECONDS);
            if (!completed) {
                process.destroyForcibly();
            }
            assertThat(completed).as("Браузерная проверка завершилась вовремя").isTrue();
            assertThat(process.exitValue()).as(Files.readString(output.resolve("browser.log"))).isZero();
            assertThat(players.count()).isEqualTo(playersBefore);
            for (var account : accounts) {
                assertThat(history.revision(account.blocked().id())).isEqualTo(account.blocked().latest());
                assertThat(history.revision(account.cancelled().id())).isEqualTo(account.cancelled().latest());
                if (account.owner().getRole() == OwnerRole.CLUB_ADMIN) {
                    assertThat(history.list(account.ready().id(), account.owner())).hasSize(7);
                    assertThat(kings.getCurrentState(account.ready().king()).getCourts().get(0).getResult()).isNotNull();
                } else {
                    assertThat(history.revision(account.ready().id())).isEqualTo(account.ready().latest());
                    assertThat(kings.getCurrentState(account.ready().king()).getCourts().get(0).getResult()).isNull();
                }
            }
            verifyNoInteractions(email, notifications);
        } finally {
            Files.deleteIfExists(input);
        }
    }
}
