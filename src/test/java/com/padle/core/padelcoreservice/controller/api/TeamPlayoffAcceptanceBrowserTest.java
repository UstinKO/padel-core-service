package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffAddTeamRequest;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.padelcoreservice.service.TournamentNotificationService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoRoundRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

@EnabledIfSystemProperty(named = "browser.qa", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "app.scheduling.enabled=false", "recaptcha.enabled=false",
        "app.security.whitelisted-ips=127.0.0.1",
        "spring.datasource.url=${PLAYOFF_QA_DB_URL:jdbc:postgresql://${BROWSER_QA_DB_HOST:localhost}:5432/padel_browser_qa}",
        "spring.datasource.username=${PLAYOFF_QA_DB_USER:epadel_user}",
        "spring.datasource.password=${PLAYOFF_QA_DB_PASSWORD:test}",
        "app.auth.google-enabled=false", "telegram.enabled=false", "telegram.players.enabled=false",
        "app.analytics.meta.enabled=false", "app.analytics.ga4-id=", "app.analytics.clarity-id=",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false", "spring.mail.username=", "spring.mail.password=",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test", "recaptcha.site-key=test", "recaptcha.secret-key=test"
})
class TeamPlayoffAcceptanceBrowserTest {
    @LocalServerPort int port;
    @Autowired RoundRobinHelpFixtures accounts;
    @Autowired TeamPlayoffService service;
    @Autowired TournamentRepository events;
    @Autowired PlayerRepository players;
    @Autowired AmericanoMatchRepository matches;
    @Autowired AmericanoRoundRepository rounds;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ObjectMapper json;
    @MockitoBean EmailService email;
    @MockitoBean TournamentNotificationService notifications;

    record Scenario(long event, int pairs, int courts, String email, String role, long lastQualification, long early) {}
    record Fixture(String baseUrl, String password, List<Scenario> scenarios) {}

    @Test
    void fullMatrixCompletesThroughBrowserWithoutDiscardingDrafts() throws Exception {
        String password = "Isolated-playoff-QA!";
        var scenarios = new TransactionTemplate(transactions).execute(status -> {
            var owners = List.of(OwnerRole.SUPER_ADMIN, OwnerRole.ADMIN, OwnerRole.ORGANIZER, OwnerRole.CLUB_ADMIN)
                    .stream().map(role -> accounts.owner(role, password)).toList();
            return IntStream.rangeClosed(8, 16).boxed().flatMap(count -> List.of(4, 5).stream()
                    .map(courtCount -> seed(owners.get(((count - 8) * 2 + courtCount - 4) % owners.size()), count, courtCount))).toList();
        });
        assertThat(scenarios).hasSize(18);
        var input = Files.createTempFile("playoff-acceptance-", ".json");
        var output = Path.of("target/team-playoff-acceptance-qa");
        Files.createDirectories(output);
        Files.writeString(input, json.writeValueAsString(new Fixture("http://127.0.0.1:" + port, password, scenarios)));
        try {
            var process = new ProcessBuilder("node", "tests/browser/team-playoff-acceptance.browser.mjs", input.toString())
                    .redirectErrorStream(true).redirectOutput(output.resolve("browser.log").toFile()).start();
            boolean finished = process.waitFor(900, TimeUnit.SECONDS);
            if (!finished) process.destroyForcibly();
            assertThat(finished).as("Браузерная матрица завершилась вовремя").isTrue();
            assertThat(process.exitValue()).as(Files.readString(output.resolve("browser.log"))).isZero();
            new TransactionTemplate(transactions).executeWithoutResult(status -> scenarios.forEach(scenario -> {
                assertThat(events.findById(scenario.event()).orElseThrow().getEstado()).isEqualTo(TournamentStatus.FINALIZADO);
                assertThat(service.getQueue(scenario.event())).isEmpty();
                assertThat(service.getActiveMatches(scenario.event())).isEmpty();
                assertThat(rounds.findByTournamentIdOrderByRoundNumberAsc(scenario.event())).allMatch(round -> round.isCompleted());
                assertThat(matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(scenario.event())).allMatch(match -> match.isCompleted());
                assertThat(service.qualificationSchedulingState(scenario.event()).teams()).allMatch(team -> "finished".equals(team.state()));
            }));
            verifyNoInteractions(email, notifications);
        } finally {
            Files.deleteIfExists(input);
        }
    }

    private Scenario seed(Owner owner, int count, int courts) {
        var event = event(owner, count, courts);
        var teams = IntStream.rangeClosed(1, count).mapToObj(number -> addPair(event.getId(), number)).toList();
        service.initQualification(event.getId(), courts);
        if (count == 9) return earlyScenario(owner, event.getId(), teams, count, courts);
        for (int index = 0; index < count; index++) {
            var pair = service.suggestSecondRoundPairings(event.getId()).get(0);
            var match = service.createQualificationMatch(event.getId(), pair.getTeam1().getId(), pair.getTeam2().getId(), index % courts + 1);
            service.submitQualResult(match.getId(), 6, index % 6);
        }
        service.initPlayoff(event.getId());
        return new Scenario(event.getId(), count, courts, owner.getEmail(), owner.getRole().name(), 0, 0);
    }

    private Tournament event(Owner owner, int count, int courts) {
        return events.saveAndFlush(Tournament.builder().nombre("Playoff QA " + count + "/" + courts)
                .clubId(owner.getClubIds().iterator().next()).ownerId(owner.getId())
                .tipo(TournamentType.AMERICANO_TEAMS).modalidad(Modalidad.DOBLES)
                .generoFormato(GenderFormat.MIXTO).categoriaNivel(Nivel.C7).cupoMax(count * 2)
                .precio(BigDecimal.ZERO).moneda("ARS").isActive(true).estado(TournamentStatus.REGISTRO_ABIERTO)
                .fechaInicio(LocalDate.now()).horaInicio(LocalTime.now().minusHours(1))
                .timeZone("America/Argentina/Buenos_Aires").contactoOrganizador("+5491155500999").build());
    }

    private long addPair(long eventId, int number) {
        var request = new TeamPlayoffAddTeamRequest();
        request.setPlayer1Id(player(number, "A").getId());
        request.setPlayer2Id(player(number, "B").getId());
        request.setRegistrationSource("ADMIN_MANUAL");
        request.setHasPaid(true);
        request.setAttended(true);
        return service.addTeam(eventId, request).getId();
    }

    private Scenario earlyScenario(Owner owner, long eventId, List<Long> teams, int count, int courts) {
        int[][] results = {{0,1,6,4}, {2,3,6,0}, {4,5,6,0}, {6,7,2,6},
                {5,8,0,6}, {0,4,6,2}, {1,3,6,0}, {2,7,4,6}};
        for (int[] result : results) {
            var match = service.createQualificationMatch(eventId, teams.get(result[0]), teams.get(result[1]), 1);
            service.submitQualResult(match.getId(), result[2], result[3]);
        }
        var last = service.createQualificationMatch(eventId, teams.get(6), teams.get(8), 1);
        var early = service.confirmEarlyPlayoff(eventId, teams.get(3), teams.get(5), 2);
        service.submitPlayoffResult(early.getId(), 6, 2);
        return new Scenario(eventId, count, courts, owner.getEmail(), owner.getRole().name(), last.getId(), early.getId());
    }

    private PlayerPadel player(int number, String slot) {
        return players.saveAndFlush(PlayerPadel.builder().nombre("QA Pair " + number).apellido(slot)
                .email(UUID.randomUUID() + "@example.test").passwordHash("unused-qa-profile")
                .activo(true).emailConfirmado(true).preferredLocale("ru").nivelJugador(Nivel.C7).build());
    }
}
