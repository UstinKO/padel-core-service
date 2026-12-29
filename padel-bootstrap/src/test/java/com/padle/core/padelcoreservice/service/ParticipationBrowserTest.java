package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PaymentMethod;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.support.OwnerFixtures;
import com.padle.core.persistence.tournament.Payment;
import com.padle.core.persistence.tournament.PaymentRepository;
import com.padle.core.persistence.registration.ParticipationRequestRepository;
import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.clubs.ClubRepository;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "participation.browser", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "management.health.mail.enabled=false",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:postgresql://${BROWSER_QA_DB_HOST:localhost}:${BROWSER_QA_DB_PORT:5432}/padel_browser_qa}",
        "spring.datasource.username=${SPRING_DATASOURCE_USERNAME:epadel_user}",
        "spring.datasource.password=${SPRING_DATASOURCE_PASSWORD:test}",
        "app.participation.response-email.enabled=true",
        "app.base-url=http://localhost:8080",
        "app.analytics.meta.enabled=false", "app.analytics.meta.access-token=",
        "app.analytics.ga4-id=", "app.analytics.clarity-id=",
        "disposable-email-domains.checkers.daily-updated-domains=false",
        "disposable-email-domains.checkers.reload.enabled=false",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test",
        "recaptcha.site-key=test", "recaptcha.secret-key=test"
})
class ParticipationBrowserTest {
    @LocalServerPort int port;
    @Autowired PlayerRepository players;
    @Autowired TournamentRepository tournaments;
    @Autowired ClubRepository clubs;
    @Autowired TournamentRegistrationRepository registrations;
    @Autowired ParticipationRequestRepository participation;
    @Autowired TournamentService service;
    @Autowired PasswordEncoder passwords;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ObjectMapper json;
    @MockitoBean JavaMailSender mail;

    @Autowired OwnerFixtures owners;
    @Autowired PaymentRepository payments;

    private record RosterFixture(String baseUrl, String admin, String organizer, String player,
                                 String password, long eventId, long hiddenId, long singleId) {}

    @Test
    void pairRosterUsesRealSessionsAndPublicAndPrivateViews() throws Exception {
        when(mail.createMimeMessage()).thenAnswer(call -> new MimeMessage(Session.getInstance(new Properties())));
        var fixture = new TransactionTemplate(transactions).execute(status -> seedRoster());
        var input = Files.createTempFile("padel-pair-roster-", ".json");
        try {
            Files.writeString(input, json.writeValueAsString(fixture));
            var browser = new ProcessBuilder("node", "tests/browser/pair-roster.browser.mjs", input.toString())
                    .inheritIO().start();
            boolean finished = browser.waitFor(180, TimeUnit.SECONDS);
            if (!finished) browser.destroyForcibly();
            assertThat(finished).isTrue();
            assertThat(browser.exitValue()).isZero();
        } finally {
            Files.deleteIfExists(input);
        }
    }

    private RosterFixture seedRoster() {
        String suffix = UUID.randomUUID().toString();
        String password = "Local-" + suffix;
        String hash = passwords.encode(password);
        var club = clubs.saveAndFlush(Club.builder().nombre("Roster " + suffix).isActive(true).build());
        var admin = staff(OwnerRole.ADMIN, hash, club);
        var organizer = staff(OwnerRole.ORGANIZER, hash, club);
        var event = rosterEvent(organizer, club, true);
        var hidden = rosterEvent(admin, club, false);
        var a = player("Alma", suffix, hash, false);
        var b = player("Bruno", suffix, hash, false);
        var booking = UUID.randomUUID();
        var first = row(event, a, b, a.getId(), booking, RegistrationStatus.CONFIRMED, 1);
        var second = row(event, b, a, a.getId(), booking, RegistrationStatus.CONFIRMED, 1);
        var now = PairTermsService.now();
        for (var r : List.of(first, second)) {
            r.setPairTermsVersion(1);
            r.setPairTermsAcceptedBy(a.getId());
            r.setPairTermsAcceptedAt(now.minusDays(1));
            r.setPairTermsPricePerPlayer(new BigDecimal("1000.00"));
            r.setPairTermsCurrency("ARS");
            r.setPairTermsFreeUntil(now.plusHours(1));
            r.setPairTermsLateFraction(new BigDecimal("0.50"));
            registrations.saveAndFlush(r);
            payments.saveAndFlush(Payment.builder().registration(r).pairBookingId(booking)
                    .amount(new BigDecimal(r == first ? "400.00" : "700.00")).currency("ARS")
                    .status(PaymentStatus.PAID).paymentMethod(PaymentMethod.BANK_TRANSFER).build());
        }
        pair(event, player("Clara", suffix, hash, false), player("Diego", suffix, hash, false),
                RegistrationStatus.CONFIRMED, 2);
        pair(event, player("Elena", suffix, hash, false), player("Fabio", suffix, hash, false),
                RegistrationStatus.CONFIRMED, 3);
        pair(event, player("Gustavo", suffix, hash, false), player("Hugo", suffix, hash, false),
                RegistrationStatus.WAITLIST, 1);
        var single = registrations.saveAndFlush(TournamentRegistration.builder().tournament(event)
                .player(player("Ivan", suffix, hash, false)).status(RegistrationStatus.SOLO_SEARCH)
                .pairBookingId(UUID.randomUUID()).queuedAt(java.time.LocalDateTime.now().minusHours(1)).build());
        pair(hidden, player("Julia", suffix, hash, false), player("Kevin", suffix, hash, false),
                RegistrationStatus.CONFIRMED, 1);
        return new RosterFixture("http://127.0.0.1:" + port, admin.getEmail(), organizer.getEmail(), a.getEmail(),
                password, event.getId(), hidden.getId(), single.getId());
    }

    private Owner staff(OwnerRole role, String hash, Club club) {
        return owners.saveAndFlush(Owner.builder().email(UUID.randomUUID() + "@example.test").password(hash)
                .firstName("Roster").lastName("QA").role(role).isActive(true)
                .clubIds(new java.util.HashSet<>(java.util.Set.of(club.getId()))).build());
    }

    private Tournament rosterEvent(Owner owner, Club club, boolean visible) {
        return tournaments.saveAndFlush(Tournament.builder().nombre("Roster QA " + visible).clubId(club.getId())
                .ownerId(owner.getId()).fechaInicio(LocalDate.now().plusDays(3)).horaInicio(LocalTime.NOON)
                .tipo(TournamentType.AMERICANO_TEAMS).modalidad(Modalidad.DOBLES).generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.TODOS).cupoMax(3).precio(new BigDecimal("1000.00")).moneda("ARS")
                .estado(TournamentStatus.REGISTRO_ABIERTO).mostrarParticipantes(visible)
                .contactoOrganizador("qa@example.test").build());
    }

    record Fixture(String baseUrl, String email, String strangerEmail, String password, long eventId,
                   long bookerId, long guestId, long queuedId) {}

    @Test
    void promotedBookerUsesEmailAndCabinetWithoutReleasingPlaceUntilBothDecline() throws Exception {
        var messages = new LinkedBlockingQueue<MimeMessage>();
        when(mail.createMimeMessage()).thenAnswer(call -> new MimeMessage(Session.getInstance(new Properties())));
        doAnswer(call -> { messages.add(call.getArgument(0)); return null; }).when(mail).send(any(MimeMessage.class));

        var fixture = new TransactionTemplate(transactions).execute(status -> seed());
        for (long id : new long[] {fixture.bookerId(), fixture.guestId()}) {
            var row = registrations.findByTournamentIdAndPlayerId(fixture.eventId(), id).orElseThrow();
            assertThat(row.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
            assertThat(participation.findByRegistrationIdAndSupersededAtIsNull(row.getId())).isPresent();
        }
        var link = Pattern.compile("/participacion/[0-9a-f-]{36}");
        String bookerPath = "";
        String guestPath = "";
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while ((bookerPath.isBlank() || guestPath.isBlank()) && System.nanoTime() < end) {
            var message = messages.poll(1, TimeUnit.SECONDS);
            if (message == null) continue;
            message.saveChanges();
            String html = htmlBody(message);
            var match = link.matcher(html);
            if (!match.find()) continue;
            assertThat(message.getAllRecipients()[0].toString()).isEqualTo(fixture.email());
            if (html.contains("compañero invitado")) guestPath = match.group();
            else bookerPath = match.group();
        }
        assertThat(bookerPath).isNotBlank();
        assertThat(guestPath).isNotBlank().isNotEqualTo(bookerPath);

        var input = Files.createTempFile("padel-participation-browser-", ".json");
        try {
            Files.writeString(input, json.writeValueAsString(new BrowserInput(fixture, bookerPath, guestPath)));
            var browser = new ProcessBuilder("node", "tests/browser/participation.browser.mjs", input.toString())
                    .inheritIO().start();
            boolean finished = browser.waitFor(90, TimeUnit.SECONDS);
            if (!finished) browser.destroyForcibly();
            assertThat(finished).isTrue();
            assertThat(browser.exitValue()).isZero();
        } finally {
            Files.deleteIfExists(input);
        }

        assertThat(registrations.findByTournamentIdAndPlayerId(fixture.eventId(), fixture.bookerId()).orElseThrow()
                .getStatus()).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(registrations.findByTournamentIdAndPlayerId(fixture.eventId(), fixture.guestId()).orElseThrow()
                .getStatus()).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(registrations.findByTournamentIdAndPlayerId(fixture.eventId(), fixture.queuedId()).orElseThrow()
                .getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
    }

    private record BrowserInput(Fixture fixture, String bookerPath, String guestPath) {}

    private Fixture seed() {
        String suffix = UUID.randomUUID().toString();
        String password = "Local-" + suffix;
        String hash = passwords.encode(password);
        var club = clubs.saveAndFlush(Club.builder().nombre("Club QA " + suffix).isActive(true).build());
        var event = tournaments.saveAndFlush(Tournament.builder().nombre("Americano QA reserva").clubId(club.getId())
                .fechaInicio(LocalDate.now().plusDays(3)).horaInicio(LocalTime.NOON).tipo(TournamentType.AMERICANO)
                .modalidad(Modalidad.DOBLES).generoFormato(GenderFormat.MIXTO).categoriaNivel(Nivel.C9)
                .cupoMax(1).precio(BigDecimal.ZERO).moneda("ARS").estado(TournamentStatus.REGISTRO_ABIERTO)
                .contactoOrganizador("qa@example.test").build());
        var first = player("Primero", suffix, hash, false);
        var second = player("Segundo", suffix, hash, false);
        var booker = player("Titular", suffix, hash, false);
        var guest = player("Invitado", suffix, hash, true);
        var queued = player("Reserva", suffix, hash, false);
        var queuedPartner = player("Siguiente", suffix, hash, false);
        var stranger = player("Ajeno", suffix, hash, false);
        pair(event, first, second, RegistrationStatus.CONFIRMED, 1);
        pair(event, booker, guest, RegistrationStatus.WAITLIST, 1);
        pair(event, queued, queuedPartner, RegistrationStatus.WAITLIST, 2);
        service.cancelPairRegistration(event.getId(), first.getId(), "QA");
        return new Fixture("http://127.0.0.1:" + port, booker.getEmail(), stranger.getEmail(), password, event.getId(),
                booker.getId(), guest.getId(), queued.getId());
    }

    private PlayerPadel player(String name, String suffix, String hash, boolean guest) {
        return players.saveAndFlush(PlayerPadel.builder().nombre(name).apellido("QA")
                .email(name.toLowerCase(java.util.Locale.ROOT) + "-" + suffix + (guest ? "@1padel.guest" : "@example.test"))
                .passwordHash(hash).activo(true).emailConfirmado(true).preferredLocale("es").nivelJugador(Nivel.C9).playingSide(PlayingSide.EITHER).build());
    }

    private void pair(Tournament event, PlayerPadel first, PlayerPadel second, RegistrationStatus status, int position) {
        UUID booking = UUID.randomUUID();
        registrations.saveAndFlush(row(event, first, second, first.getId(), booking, status, position));
        registrations.saveAndFlush(row(event, second, first, first.getId(), booking, status, position));
    }

    private TournamentRegistration row(Tournament event, PlayerPadel player, PlayerPadel partner, long booker,
                                       UUID booking, RegistrationStatus status, int position) {
        return TournamentRegistration.builder().tournament(event).player(player).partner(partner).isDoubleRegistration(true)
                .mainPlayerId(booker).pairBookedBy(booker).pairBookingId(booking).status(status)
                .position(status == RegistrationStatus.CONFIRMED ? position : null)
                .waitlistPosition(status == RegistrationStatus.WAITLIST ? position : null).build();
    }

    private static String htmlBody(Part part) throws Exception {
        if (part.isMimeType("text/html")) return (String) part.getContent();
        if (part.getContent() instanceof MimeMultipart multipart) return htmlBody(multipart.getBodyPart(0));
        return "";
    }
}
