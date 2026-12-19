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
import com.padle.core.persistence.conduct.americano.AmericanoMatch;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffOpponentSources;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

@EnabledIfSystemProperty(named = "browser.qa", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "app.scheduling.enabled=false", "recaptcha.enabled=false",
        "app.security.whitelisted-ips=127.0.0.1",
        "spring.datasource.url=${OPPONENT_QA_DB_URL:jdbc:postgresql://${BROWSER_QA_DB_HOST:localhost}:5432/padel_browser_qa}",
        "spring.datasource.username=${OPPONENT_QA_DB_USER:epadel_user}",
        "spring.datasource.password=${OPPONENT_QA_DB_PASSWORD:test}",
        "app.auth.google-enabled=false", "telegram.enabled=false", "telegram.players.enabled=false",
        "app.analytics.meta.enabled=false", "app.analytics.ga4-id=", "app.analytics.clarity-id=",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false", "spring.mail.username=", "spring.mail.password=",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test", "recaptcha.site-key=test", "recaptcha.secret-key=test"
})
class PlayoffOpponentBrowserTest {
    @LocalServerPort int port;
    @Autowired RoundRobinHelpFixtures accounts;
    @Autowired TeamPlayoffService service;
    @Autowired TeamPlayoffOpponentSources sources;
    @Autowired TournamentRepository events;
    @Autowired PlayerRepository players;
    @Autowired AmericanoMatchRepository matches;
    @Autowired AmericanoTeamRepository teams;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ObjectMapper json;
    @MockitoBean EmailService email;
    @MockitoBean TournamentNotificationService notifications;

    record Fixture(String baseUrl, String email, String password, long event, long source, long draft,
                   long confirmed, long unknown) {}

    @Test
    void expectedOpponentUpdatesWithoutDiscardingScores() throws Exception {
        String password = "Isolated-opponent-QA!";
        var fixture = new TransactionTemplate(transactions).execute(status -> {
            var owner = accounts.owner(OwnerRole.SUPER_ADMIN, password);
            var event = seed(owner);
            matches.findByTournamentIdAndPlayoffStage(event.getId(), PlayoffStage.QUARTER_FINAL)
                    .get(0).getRound().setNote(null);
            var waiting = sources.read(event.getId()).waiting();
            assertThat(waiting).hasSize(4);
            var first = waiting.get(0).source().matchId();
            var draft = waiting.get(1).source().matchId();
            // Сохранённая частичная связь из прежней модели проведения; проекция её не записывает.
            var confirmed = seed(owner);
            var link = sources.read(confirmed.getId()).waiting().get(0);
            var source = matches.findById(link.source().matchId()).orElseThrow();
            source.setNextMatchId(link.destinationMatchId()); source.setNextMatchSlot(2);
            var destination = matches.findById(link.destinationMatchId()).orElseThrow();
            destination.setTeam1Id(link.team().id());
            matches.saveAndFlush(source); matches.saveAndFlush(destination);
            // Неполный импортированный источник должен дать UNKNOWN без выдуманного соперника.
            var unknown = seed(owner);
            matches.findByTournamentIdAndPlayoffStage(unknown.getId(), PlayoffStage.QUARTER_FINAL)
                    .get(0).getRound().setNote("LEGACY_STAGE");
            matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(unknown.getId()).stream()
                    .filter(m -> m.getPlayoffStage() == PlayoffStage.ROUND_OF_16)
                    .forEach(m -> {m.setTeam2Id(null); matches.save(m);});
            matches.flush();
            return new Fixture("http://127.0.0.1:" + port, owner.getEmail(), password,
                    event.getId(), first, draft, confirmed.getId(), unknown.getId());
        });
        var input = Files.createTempFile("playoff-opponents-", ".json");
        var output = Path.of("target/playoff-opponents-qa");
        Files.createDirectories(output);
        Files.writeString(input, json.writeValueAsString(fixture));
        try {
            var process = new ProcessBuilder("node", "tests/browser/playoff-opponents.browser.mjs", input.toString())
                    .redirectErrorStream(true).redirectOutput(output.resolve("browser.log").toFile()).start();
            boolean finished = process.waitFor(360, TimeUnit.SECONDS);
            if (!finished) process.destroyForcibly();
            assertThat(finished).isTrue();
            assertThat(process.exitValue()).as(Files.readString(output.resolve("browser.log"))).isZero();
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                var draft = matches.findById(fixture.draft()).orElseThrow();
                assertThat(draft.isCompleted()).isTrue();
                assertThat(draft.getTeam1Games()).isEqualTo(6);
                assertThat(draft.getTeam2Games()).isEqualTo(5);
                var source = matches.findById(fixture.source()).orElseThrow();
                assertThat(source.getTeam1Games()).isEqualTo(6);
                assertThat(source.getTeam2Games()).isEqualTo(3);
            });
            verifyNoInteractions(email, notifications);
        } finally { Files.deleteIfExists(input); }
    }

    record BracketCase(long event, int pairs, boolean advanced, long draft) {}
    record BracketSuite(String baseUrl, String email, String password, List<BracketCase> cases) {}

    @Test
    void connectedBracketPreservesDraftsForTwelveAndSixteenPairs() throws Exception {
        String password = "Isolated-bracket-QA!";
        var fixture = new TransactionTemplate(transactions).execute(status -> {
            var owner = accounts.owner(OwnerRole.SUPER_ADMIN, password);
            var cases = new ArrayList<BracketCase>();
            for (int count : List.of(12, 16)) {
                for (boolean advanced : List.of(false, true)) {
                    var event = seed(owner, count);
                    if (advanced) {
                        for (var stage : List.of(PlayoffStage.ROUND_OF_16, PlayoffStage.QUARTER_FINAL, PlayoffStage.SEMI_FINAL)) {
                            finishStage(event.getId(), stage);
                        }
                    }
                    var draft = matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(event.getId()).stream()
                            .filter(match -> match.getPlayoffStage() != null && !match.isCompleted() && match.getTeam1Id() != null
                                    && match.getTeam2Id() != null && match.getCourtNumber() != null).findFirst().orElseThrow();
                    cases.add(new BracketCase(event.getId(), count, advanced, draft.getId()));
                }
            }
            return new BracketSuite("http://127.0.0.1:" + port, owner.getEmail(), password, cases);
        });
        var input = Files.createTempFile("playoff-bracket-", ".json");
        var output = Path.of("target/playoff-bracket-qa");
        Files.createDirectories(output);
        Files.writeString(input, json.writeValueAsString(fixture));
        try {
            var process = new ProcessBuilder("node", "tests/browser/playoff-bracket.browser.mjs", input.toString())
                    .redirectErrorStream(true).redirectOutput(output.resolve("browser.log").toFile()).start();
            boolean finished = process.waitFor(600, TimeUnit.SECONDS);
            if (!finished) process.destroyForcibly();
            assertThat(finished).isTrue();
            assertThat(process.exitValue()).as(Files.readString(output.resolve("browser.log"))).isZero();
            new TransactionTemplate(transactions).executeWithoutResult(status -> fixture.cases().forEach(example -> {
                var draft = matches.findById(example.draft()).orElseThrow();
                assertThat(draft.isCompleted()).isFalse();
                assertThat(draft.getTeam1Games()).isNull();
                assertThat(draft.getTeam2Games()).isNull();
            }));
            verifyNoInteractions(email, notifications);
        } finally { Files.deleteIfExists(input); }
    }

    private void finishStage(long eventId, PlayoffStage stage) {
        while (true) {
            var pending = matches.findByTournamentIdAndPlayoffStage(eventId, stage).stream()
                    .filter(match -> !match.isCompleted()).sorted(Comparator.comparing(
                            AmericanoMatch::getCourtNumber,
                            Comparator.nullsLast(Comparator.naturalOrder()))).toList();
            if (pending.isEmpty()) return;
            var match = pending.get(0);
            if (match.getCourtNumber() == null) {
                var occupied = matches.findByTournamentIdOrderByRoundIdAscMatchNumberAsc(eventId).stream()
                        .filter(other -> !other.isCompleted() && other.getCourtNumber() != null)
                        .map(AmericanoMatch::getCourtNumber).toList();
                int court = IntStream.rangeClosed(1, 5).filter(value -> !occupied.contains(value)).findFirst().orElseThrow();
                service.confirmPlayoffPair(match.getId(), false, null);
                service.assignCourtToQueuedMatch(match.getId(), court);
            }
            service.submitPlayoffResult(match.getId(), 6, 4);
        }
    }

    private Tournament seed(Owner owner) { return seed(owner, 12); }

    private Tournament seed(Owner owner, int count) {
        var event = events.saveAndFlush(Tournament.builder().nombre("Opponent QA — " + count + " parejas")
                .clubId(owner.getClubIds().iterator().next()).ownerId(owner.getId()).tipo(TournamentType.AMERICANO_TEAMS)
                .modalidad(Modalidad.DOBLES).generoFormato(GenderFormat.MIXTO).categoriaNivel(Nivel.C7)
                .testTournament(true).cupoMax(count * 2).precio(BigDecimal.ZERO).moneda("ARS").isActive(true).estado(TournamentStatus.CERRADO)
                .fechaInicio(LocalDate.now()).horaInicio(LocalTime.of(10, 0)).timeZone("America/Argentina/Buenos_Aires")
                .contactoOrganizador("+12025550999").build());
        var teams = IntStream.rangeClosed(1, count).mapToObj(number -> {
            var request = new TeamPlayoffAddTeamRequest();
            request.setPlayer1Id(player(number, "A").getId());
            request.setPlayer2Id(player(number, "B").getId());
            request.setHasPaid(true); request.setAttended(true); request.setRegistrationSource("ADMIN_MANUAL");
            return service.addTeam(event.getId(), request).getId();
        }).toList();
        service.initQualification(event.getId(), 5);
        var pairs = new ArrayList<int[]>();
        if (count == 12) {
            pairs.addAll(Arrays.asList(new int[][] {{0,1},{2,3},{4,5},{6,7},{8,9},{10,11},{1,3},{5,7},{0,2},{4,6},{8,10},{9,11}}));
        } else {
        for (int i = 0; i < count; i += 2) pairs.add(new int[] {i, i + 1});
        for (int i = 0; i < count; i += 4) {
            pairs.add(new int[] {i, i + 2}); pairs.add(new int[] {i + 1, i + 3});
        }
        }
        for (int[] pair : pairs) {
            var match = service.createQualificationMatch(event.getId(), teams.get(pair[0]), teams.get(pair[1]), 1);
            service.submitQualResult(match.getId(), 6, 4);
        }
        service.initPlayoff(event.getId());
        return event;
    }

    private PlayerPadel player(int number, String side) {
        return players.saveAndFlush(PlayerPadel.builder().nombre("QA Pair " + number).apellido(side)
                .email(UUID.randomUUID() + "@example.test").passwordHash("!isolated-no-login")
                .activo(true).emailConfirmado(true).preferredLocale("ru").nivelJugador(Nivel.C7).build());
    }

}
