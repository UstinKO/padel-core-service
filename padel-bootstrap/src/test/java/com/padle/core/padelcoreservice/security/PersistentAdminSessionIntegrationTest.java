package com.padle.core.padelcoreservice.security;

import com.padle.core.application.identity.OwnerAccount.Role;
import com.padle.core.persistence.identity.OwnerEntity;
import com.padle.core.persistence.identity.OwnerRepository;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;
import java.util.Map;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import liquibase.integration.spring.SpringLiquibase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import com.padle.core.persistence.identity.PlayerPadel;
import static com.padle.core.padelcoreservice.support.PlayerFixtures.principal;
import com.padle.core.padelcoreservice.security.oauth2.OAuth2PlayerPrincipal;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.security.persistent-web-sessions=true", "app.scheduling.enabled=false",
        "app.security.whitelisted-ips=127.0.0.1,0:0:0:0:0:0:0:1",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false",
        "spring.mail.username=test@example.test", "spring.mail.password=test-password",
        "spring.security.oauth2.client.registration.google.client-id=test-client-id",
        "spring.security.oauth2.client.registration.google.client-secret=test-client-secret",
        "recaptcha.site-key=test-site-key", "recaptcha.secret-key=test-secret-key"
})
@Import(PersistentAdminSessionIntegrationTest.Fixture.class)
class PersistentAdminSessionIntegrationTest {
    private static final Instant START = Instant.now();
    @LocalServerPort int port;
    @Autowired OwnerRepository owners;
    @Autowired PasswordEncoder passwords;
    @Autowired MutableClock clock;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @Autowired Probe probe;
    @MockitoSpyBean JdbcIndexedSessionRepository sessionRepository;
    @Autowired ApplicationContext context;

    @BeforeEach
    void reset() { clock.now = START; probe.writes.set(0); }

    @ParameterizedTest
    @EnumSource(Role.class)
    void browserSessionHasFixedTwelveHoursAndCannotReplayExpiredMutation(Role role) throws Exception {
        var owner = create(role);
        var browser = login(owner);
        var sid = new String(Base64.getDecoder().decode(cookie(browser.cookies, "JSESSIONID")), StandardCharsets.UTF_8);
        var reloadedStore = new JdbcIndexedSessionRepository(jdbc, new TransactionTemplate(transactions));
        Session stored = reloadedStore.findById(sid);
        assertThat(stored).isNotNull();
        assertThat(stored.getMaxInactiveInterval()).isEqualTo(Duration.ofHours(12));
        var grant = (AdminSessionPolicy.Grant) stored.getAttribute(AdminSessionPolicy.GRANT);
        assertThat(grant.expiresAt()).isEqualTo(START.plus(Duration.ofHours(12)));
        for (long elapsed : new long[]{3600, 5 * 3600, 8 * 3600, 43199}) {
            clock.now = START.plusSeconds(elapsed);
            assertThat(get(browser, "/session-qa/probe").statusCode()).isEqualTo(200);
        }
        var secondTab = new Browser(HttpClient.newBuilder().cookieHandler(browser.cookies).build(), browser.cookies);
        assertThat(get(secondTab, "/session-qa/probe").statusCode()).isEqualTo(200);
        clock.now = START.plusSeconds(43200);
        var expired = post(browser, "/session-qa/probe", "");
        assertThat(expired.statusCode()).isEqualTo(401);
        assertThat(probe.writes.get()).isZero();
        assertThat(get(browser, "/session-qa/probe").statusCode()).isEqualTo(302);
        assertThat(reloadedStore.findById(sid)).isNull();
    }

    @Test
    void sessionWriteCommitsIndependentlyOfBusinessRollbackWithOneDataSource() {
        assertThat(context.getBeansOfType(DataSource.class)).hasSize(1);
        assertThat(context.getBeansOfType(SpringLiquibase.class)).hasSize(1);
        assertThat(context.getBeansOfType(EntityManagerFactory.class)).hasSize(1);
        assertSessionSurvivesRollback(sessionRepository);
    }

    private <S extends Session> void assertSessionSurvivesRollback(SessionRepository<S> repository) {
        S session = repository.createSession();
        session.setAttribute("probe", "independent");
        try {
            var owner = create(Role.ADMIN);
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                var current = owners.findById(owner.getId()).orElseThrow();
                current.setFirstName("Rolled back");
                owners.saveAndFlush(current);
                repository.save(session);
                status.setRollbackOnly();
            });
            assertThat(owners.findById(owner.getId()).orElseThrow().getFirstName()).isEqualTo(owner.getFirstName());
            var stored = repository.findById(session.getId());
            assertThat(stored).isNotNull();
            assertThat(stored.<String>getAttribute("probe")).isEqualTo("independent");
        } finally {
            repository.deleteById(session.getId());
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void skipsUnsupportedCookieBeforeJdbcAndKeepsValidSession(CapturedOutput output) throws Exception {
        var browser = login(create(Role.SUPER_ADMIN));
        var activeCookie = cookie(browser.cookies, "JSESSIONID");
        var unsupportedId = "unsupported-test-session-" + UUID.randomUUID();
        var unsupportedCookie = Base64.getEncoder().encodeToString(unsupportedId.getBytes(StandardCharsets.UTF_8));
        var client = HttpClient.newHttpClient();

        var publicPage = client.send(HttpRequest.newBuilder(uri("/"))
                .header("Cookie", "JSESSIONID=" + unsupportedCookie).GET().build(), HttpResponse.BodyHandlers.discarding());
        assertThat(publicPage.statusCode()).isEqualTo(200);

        var anonymousProbe = client.send(HttpRequest.newBuilder(uri("/session-qa/probe"))
                .header("Cookie", "JSESSIONID=" + unsupportedCookie).GET().build(), HttpResponse.BodyHandlers.discarding());
        assertThat(anonymousProbe.statusCode()).isEqualTo(302);

        var authenticatedProbe = client.send(HttpRequest.newBuilder(uri("/session-qa/probe"))
                .header("Cookie", "JSESSIONID=" + unsupportedCookie + "; JSESSIONID=" + activeCookie).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(authenticatedProbe.statusCode()).isEqualTo(200);

        verify(sessionRepository, never()).findById(unsupportedId);
        assertThat(output.getAll())
                .containsPattern("session_cookie_rejected requestId=[a-f0-9]{8} undecodable=0 nonText=0 unsupported=1 accepted=0")
                .containsPattern("session_cookie_rejected requestId=[a-f0-9]{8} undecodable=0 nonText=0 unsupported=1 accepted=1")
                .doesNotContain(unsupportedId, unsupportedCookie, activeCookie);
    }

    @Test
    void logoutDeletesStoredSessionAndCannotBeReused() throws Exception {
        var browser = login(create(Role.SUPER_ADMIN));
        var originalCookie = cookie(browser.cookies, "JSESSIONID");
        assertThat(post(browser, "/logout", "").statusCode()).isEqualTo(302);
        var stale = HttpClient.newHttpClient().send(HttpRequest.newBuilder(uri("/session-qa/probe"))
                .header("Cookie", "JSESSIONID=" + originalCookie).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(stale.statusCode()).isEqualTo(302);
    }

    @Test
    void validLongEmailFitsPersistentSessionIndex() throws Exception {
        var owner = create(Role.ADMIN);
        owner.setEmail("qa-session-" + "a".repeat(125) + UUID.randomUUID() + "@example.test");
        owners.saveAndFlush(owner);
        assertThat(get(login(owner), "/session-qa/probe").statusCode()).isEqualTo(200);
    }

    @Test
    void playerAndGoogleAuthorizationStateRemainSerializable() {
        var player = principal(PlayerPadel.builder()
                .id(19L).email("qa-player@example.test").nombre("QA").apellido("Player").build());
        var google = new OAuth2PlayerPrincipal(new DefaultOAuth2User(
                List.of(new SimpleGrantedAuthority("ROLE_PLAYER")), Map.of("sub", "qa-subject"), "sub"), player);
        var authorization = OAuth2AuthorizationRequest.authorizationCode().authorizationUri("https://example.test/authorize")
                .clientId("qa-client").redirectUri("http://localhost/callback").state("qa-state").build();
        roundTrip(sessionRepository, player, google, authorization);
    }

    private static <S extends Session> void roundTrip(SessionRepository<S> repository, PlayerPrincipal player,
                                                     OAuth2PlayerPrincipal google, OAuth2AuthorizationRequest authorization) {
        S session = repository.createSession();
        session.setAttribute("player", player);
        session.setAttribute("google", google);
        session.setAttribute("authorization", authorization);
        repository.save(session);
        Session restored = repository.findById(session.getId());
        assertThat(((PlayerPrincipal) restored.getAttribute("player")).getEmail()).isEqualTo(player.getEmail());
        assertThat(((OAuth2PlayerPrincipal) restored.getAttribute("google")).getAttributes()).containsEntry("sub", "qa-subject");
        assertThat(((OAuth2AuthorizationRequest) restored.getAttribute("authorization")).getState()).isEqualTo("qa-state");
        repository.deleteById(session.getId());
    }

    @Test
    void realPasswordRoleAndBlockChangesStopExistingSession() throws Exception {
        for (String change : new String[]{"password", "role", "block", "clubs"}) {
            var owner = create(Role.ORGANIZER);
            var browser = login(owner);
            switch (change) {
                case "password" -> owner.setPassword(passwords.encode("changed-qa-password"));
                case "role" -> owner.setRole(Role.ADMIN);
                case "block" -> owner.setIsActive(false);
                case "clubs" -> owner.setClubId(7890L);
                default -> throw new AssertionError(change);
            }
            owners.saveAndFlush(owner);
            assertThat(get(browser, "/session-qa/probe").statusCode()).isEqualTo(302);
            assertThat(get(browser, "/session-qa/probe").statusCode()).isEqualTo(302);
        }
    }

    private OwnerEntity create(Role role) {
        return owners.saveAndFlush(OwnerEntity.builder().email("qa-session-" + UUID.randomUUID() + "@example.test")
                .firstName("QA").lastName("Session").role(role).password(passwords.encode("qa-session-password"))
                .isActive(true).build());
    }

    private Browser login(OwnerEntity owner) throws Exception {
        var cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        var browser = new Browser(HttpClient.newBuilder().cookieHandler(cookies).build(), cookies);
        assertThat(get(browser, "/login").statusCode()).isEqualTo(200);
        var response = post(browser, "/login", "username=" + URLEncoder.encode(owner.getEmail(), StandardCharsets.UTF_8)
                + "&password=qa-session-password&remember-me=on");
        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(response.headers().allValues("Set-Cookie").stream()
                .filter(v -> v.startsWith("JSESSIONID="))).anyMatch(v -> v.contains("Max-Age=43200") && v.contains("HttpOnly") && v.contains("SameSite=Lax"));
        assertThat(cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("remember-me")))
                .allMatch(c -> c.getMaxAge() == 0 || c.hasExpired());
        assertThat(get(browser, "/session-qa/probe").statusCode()).isEqualTo(200);
        return browser;
    }

    private HttpResponse<String> get(Browser browser, String path) throws Exception {
        return browser.http.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(Browser browser, String path, String body) throws Exception {
        return browser.http.send(HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/x-www-form-urlencoded")
                .header("X-XSRF-TOKEN", cookie(browser.cookies, "XSRF-TOKEN"))
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) { return URI.create("http://localhost:" + port + path); }
    private static String cookie(CookieManager cookies, String name) {
        return cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals(name)).findFirst().orElseThrow().getValue();
    }
    private record Browser(HttpClient http, CookieManager cookies) {}

    @TestConfiguration
    static class Fixture {
        @Bean @Primary MutableClock clock() { return new MutableClock(); }
        @Bean Probe probe() { return new Probe(); }
    }
    static class MutableClock extends Clock {
        volatile Instant now = START;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
    @RestController
    static class Probe {
        final AtomicInteger writes = new AtomicInteger();
        @GetMapping("/session-qa/probe") String read() { return "authenticated"; }
        @PostMapping("/session-qa/probe") int write() { return writes.incrementAndGet(); }
    }
}
