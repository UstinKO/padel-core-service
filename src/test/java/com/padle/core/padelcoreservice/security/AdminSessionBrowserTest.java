package com.padle.core.padelcoreservice.security;

import com.padle.core.application.identity.OwnerAccount.Role;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.tournament.*;
import com.padle.core.persistence.identity.*;
import com.padle.core.persistence.clubs.*;
import com.padle.core.persistence.tournament.*;
import com.padle.core.persistence.conduct.americano.*;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.padelcoreservice.service.TournamentNotificationService;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named="browser.qa", matches="true")
@ActiveProfiles("session-browser-qa")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "server.address=127.0.0.1", "app.security.persistent-web-sessions=true", "app.scheduling.enabled=false",
    "spring.datasource.url=jdbc:postgresql://${BROWSER_QA_DB_HOST:localhost}:${BROWSER_QA_DB_PORT:5432}/${BROWSER_QA_DB_NAME:padel_browser_qa}",
    "spring.datasource.username=epadel_user", "spring.datasource.password=test",
    "app.security.whitelisted-ips=127.0.0.1", "recaptcha.enabled=false", "telegram.enabled=false",
    "telegram.players.enabled=false", "app.analytics.ga4-id=", "app.analytics.clarity-id=", "app.analytics.meta.enabled=false",
    "spring.mail.username=qa@example.test", "spring.mail.password=qa-only",
    "spring.security.oauth2.client.registration.google.client-id=test", "spring.security.oauth2.client.registration.google.client-secret=test",
    "recaptcha.site-key=test", "recaptcha.secret-key=test",
    "disposable-email-domains.checkers.daily-updated-domains=false", "disposable-email-domains.checkers.reload.enabled=false"
})
@Import(AdminSessionBrowserTest.Fixture.class)
class AdminSessionBrowserTest {
    @LocalServerPort int port;
    @Autowired OwnerRepository owners;
    @Autowired ClubRepository clubs;
    @Autowired PlayerRepository players;
    @Autowired TournamentRepository events;
    @Autowired AmericanoTeamRepository teams;
    @Autowired AmericanoRoundRepository rounds;
    @Autowired AmericanoMatchRepository matches;
    @Autowired PasswordEncoder passwords;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ObjectMapper json;
    @MockitoBean EmailService email;
    @MockitoBean TournamentNotificationService notifications;
    record Account(long id,String email,String role,long event,long match) {}
    record BrowserFixture(String baseUrl,String password,List<Account> accounts) {}

    @Test
    void expiredSessionsPreserveScoreAndNeverReplayWrites() throws Exception {
        var fixture=new TransactionTemplate(transactions).execute(status->seed());
        var input=Files.createTempFile("admin-session-qa-", ".json");
        var output=Path.of("target/admin-session-qa");Files.createDirectories(output);
        Files.writeString(input,json.writeValueAsString(fixture));
        try {
            var process=new ProcessBuilder("node","tests/browser/admin-session.browser.mjs",input.toString())
                .redirectErrorStream(true).redirectOutput(output.resolve("browser.log").toFile()).start();
            boolean completed=process.waitFor(600,TimeUnit.SECONDS);
            if(!completed)process.destroyForcibly();
            assertThat(completed).isTrue();
            assertThat(process.exitValue()).as(Files.readString(output.resolve("browser.log"))).isZero();
            for(var account:fixture.accounts()) {
                var match=matches.findById(account.match()).orElseThrow();
                assertThat(match.getTeam1Games()).isNull();
                assertThat(match.getTeam2Games()).isNull();
            }
        } finally {Files.deleteIfExists(input);}
    }

    private BrowserFixture seed() {
        String suffix=UUID.randomUUID().toString();String password="Session-qa-"+suffix;
        var club=clubs.saveAndFlush(Club.builder().nombre("Session QA "+suffix).isActive(true).build());
        var accounts=Arrays.stream(Role.values()).map(role->{
            var owner=owners.saveAndFlush(OwnerEntity.builder().email("session-qa-"+role+suffix+"@example.test")
                .password(passwords.encode(password)).firstName("QA").lastName(role.name()).role(role)
                .clubId(club.getId()).clubIds(new HashSet<>(Set.of(club.getId()))).isActive(true).build());
            var event=events.saveAndFlush(Tournament.builder().nombre("Session QA").ownerId(owner.getId()).clubId(club.getId())
                .tipo(TournamentType.AMERICANO_TEAMS).modalidad(Modalidad.DOBLES).categoriaNivel(Nivel.C7)
                .generoFormato(GenderFormat.MASCULINO).fechaInicio(LocalDate.now().plusDays(5)).horaInicio(LocalTime.NOON)
                .timeZone("America/Argentina/Buenos_Aires").contactoOrganizador("+5491123456789")
                .precio(BigDecimal.TEN).moneda("ARS").cupoMax(8).estado(TournamentStatus.REGISTRO_ABIERTO).isActive(true).build());
            var first=team(event,1,suffix+role);var second=team(event,2,suffix+role);
            var round=rounds.saveAndFlush(AmericanoRound.builder().tournament(event).roundNumber(1).courts(1)
                .pointsPerMatch(6).isDoubles(true).phase(TournamentPhase.QUALIFICATION).status(AmericanoRoundStatus.IN_PROGRESS).build());
            var match=matches.saveAndFlush(AmericanoMatch.builder().tournament(event).round(round).matchNumber(1).courtNumber(1)
                .team1Id(first.getId()).team2Id(second.getId()).team1Player1(first.getPlayer1()).team1Player2(first.getPlayer2())
                .team2Player1(second.getPlayer1()).team2Player2(second.getPlayer2()).isDoubles(true)
                .startedAt(LocalDateTime.now()).status(AmericanoRoundStatus.IN_PROGRESS).build());
            return new Account(owner.getId(),owner.getEmail(),role.name(),event.getId(),match.getId());
        }).toList();
        return new BrowserFixture("http://127.0.0.1:"+port,password,accounts);
    }
    private AmericanoTeam team(Tournament event,int number,String suffix) {
        return teams.saveAndFlush(AmericanoTeam.builder().tournament(event).teamNumber(number)
            .player1(player(number+" A",suffix+number+"a")).player2(player(number+" B",suffix+number+"b"))
            .hasPaid(true).attended(true).build());
    }
    private PlayerPadel player(String name,String suffix) {
        return players.saveAndFlush(PlayerPadel.builder().nombre("QA "+name).apellido("Session")
            .email("session-"+suffix+"@example.test").passwordHash("unused").nivelJugador(Nivel.C7)
            .activo(true).emailConfirmado(true).preferredLocale("es").build());
    }
    @TestConfiguration
    static class Fixture {
        @Bean @Primary SessionClock clock(){return new SessionClock();}
        @Bean ClockEndpoint clockEndpoint(SessionClock clock){return new ClockEndpoint(clock);}
    }
    static class SessionClock extends Clock {
        volatile Instant now=Instant.now();
        @Override public ZoneId getZone(){return ZoneOffset.UTC;}
        @Override public Clock withZone(ZoneId zone){return this;}
        @Override public Instant instant(){return now;}
    }
    record ClockState(boolean ok) {}
    @RestController
    @Profile("session-browser-qa")
    static class ClockEndpoint {
        private final SessionClock clock;
        ClockEndpoint(SessionClock clock){this.clock=clock;}
        @GetMapping("/api/public/events/session-qa")
        ClockState clock(@RequestParam(defaultValue="false") boolean advance) {
            clock.now=advance?clock.now.plusSeconds(43201):Instant.now();return new ClockState(true);
        }
    }
}
