package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.padelcoreservice.support.OwnerFixtures;
import com.padle.core.application.community.AwardService;
import com.padle.core.application.community.AwardModels.Category;
import org.springframework.jdbc.core.JdbcTemplate;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.config.TelegramCampaignProperties;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import com.padle.core.padelcoreservice.model.*;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.padelcoreservice.service.TournamentNotificationService;
import java.math.BigDecimal;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfSystemProperty(named = "browser.qa", matches = "true")
// Сценарии имеют отдельные счётчики API: история рассылки не расходует лимит проверки языков.
@DirtiesContext
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.community.awards.tournament-id=100001844",
        "app.community.awards.open=true", "app.community.awards.closes-at=2099-01-01T00:00:00Z", "app.community.awards.self-voting=FORBIDDEN", "server.address=127.0.0.1", "app.scheduling.enabled=false", "telegram.enabled=false",
        "app.security.persistent-web-sessions=true", "app.security.whitelisted-ips=127.0.0.1",
        "spring.datasource.url=jdbc:postgresql://${BROWSER_QA_DB_HOST:localhost}:${BROWSER_QA_DB_PORT:5432}/${BROWSER_QA_DB_NAME:padel_browser_qa}",
        "spring.datasource.username=epadel_user", "spring.datasource.password=test",
        "telegram.players.enabled=true", "telegram.players.automatic-enabled=false",
        "app.analytics.meta.enabled=false", "app.analytics.meta.access-token=",
        "app.analytics.ga4-id=", "app.analytics.clarity-id=",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false",
        "spring.mail.username=", "spring.mail.password=",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test",
        "recaptcha.site-key=test", "recaptcha.secret-key=test"
})
class AwardBrowserTest {
    @LocalServerPort int port;
    @Autowired PlayerRepository players;
    @Autowired PasswordEncoder passwords;
    @Autowired OwnerFixtures owners;
    @Autowired ClubRepository clubs;
    @Autowired TournamentRepository tournaments;
    @Autowired JdbcTemplate jdbc;
    @Autowired AwardService awards;
    @MockitoBean EmailService email;
    record Fixture(String baseUrl,String playerEmail,String password,long targetId,long otherId,String adminEmail) {}
    @Test void realVotingPersistsAcrossReloadAndLanguagesAtDesktopAndMobileWidths() throws Exception {
        var voter=player("Voter");var target=player("Target <img src=x onerror=alert(1)>");var other=player("Other");
        var admin = owners.saveAndFlush(Owner.builder().email(UUID.randomUUID()+"@example.test")
                .password(passwords.encode("AwardTest123!")).firstName("Awards").lastName("Admin")
                .role(OwnerRole.SUPER_ADMIN).isActive(true).build());
        var club = clubs.saveAndFlush(Club.builder().nombre("Awards browser").isActive(true).build());
        var event = tournaments.saveAndFlush(Tournament.builder().nombre("Awards linked game").clubId(club.getId())
                .ownerId(admin.getId()).fechaInicio(LocalDate.now().plusDays(10)).horaInicio(LocalTime.NOON)
                .tipo(TournamentType.CANCHA_ABIERTA).modalidad(Modalidad.INDIVIDUAL).generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.TODOS).cupoMax(28).precio(new BigDecimal("40000"))
                .moneda("ARS").estado(TournamentStatus.REGISTRO_ABIERTO).contactoOrganizador("test@example.test").build());
        jdbc.update("UPDATE tournaments_db SET id=100001844 WHERE id=?", event.getId());
        var second = player("Second voter");
        awards.vote(second.getId(), Category.STABILITY, other.getId(), 0);
        awards.vote(second.getId(), Category.DREAM_PARTNER, target.getId(), 0);
        var fixture=new Fixture("http://127.0.0.1:"+port,voter.getEmail(),"AwardTest123!",target.getId(),other.getId(),admin.getEmail());
        var directory=Files.createTempDirectory("awards-browser-");var input=directory.resolve("fixture.json");
        var output=Path.of("target/community-awards-qa");Files.createDirectories(output);
        Files.writeString(input,new ObjectMapper().writeValueAsString(fixture));
        try {
            var process=new ProcessBuilder("node","tests/browser/community-awards.browser.mjs",input.toString())
                    .redirectErrorStream(true).redirectOutput(output.resolve("browser.log").toFile()).start();
            boolean completed=process.waitFor(240,TimeUnit.SECONDS);if(!completed)process.destroyForcibly();
            assertThat(completed).isTrue();assertThat(process.exitValue()).as(Files.readString(output.resolve("browser.log"))).isZero();
        } finally {Files.deleteIfExists(input);Files.deleteIfExists(directory);}
    }
    private PlayerPadel player(String name) {
        return players.saveAndFlush(PlayerPadel.builder().nombre("Awards").apellido(name)
                .email(UUID.randomUUID()+"@example.test").passwordHash(passwords.encode("AwardTest123!"))
                .activo(true).emailConfirmado(true).nivelJugador(Nivel.C9).preferredLocale("ru").build());
    }
}
