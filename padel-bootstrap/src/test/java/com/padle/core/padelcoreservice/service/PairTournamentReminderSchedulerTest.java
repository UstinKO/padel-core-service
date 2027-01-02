package com.padle.core.padelcoreservice.service;

import com.padle.core.application.notification.PairTournamentReminderScheduler;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.clubs.Club;
import com.padle.core.persistence.clubs.ClubRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

/**
 * Проверяет адресацию, шаблон и отметку о попытке отправки парного напоминания.
 */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.mail.username=test@example.com",
        "spring.mail.password=test-password",
        "spring.security.oauth2.client.registration.google.client-id=test-client-id",
        "spring.security.oauth2.client.registration.google.client-secret=test-client-secret",
        "recaptcha.site-key=test-site-key",
        "recaptcha.secret-key=test-secret-key",
})
@Transactional
class PairTournamentReminderSchedulerTest {

    @Autowired
    private PairTournamentReminderScheduler scheduler;
    @MockitoBean
    private EmailService emailService;
    @Autowired
    private TournamentRepository tournamentRepository;
    @Autowired
    private TournamentRegistrationRepository registrationRepository;
    @Autowired
    private ClubRepository clubRepository;
    @Autowired
    private PlayerRepository playerRepository;
    @Autowired
    private SpringTemplateEngine templateEngine;

    @Test
    void pairReminderUsesPlayerLocaleAndSendsOnlyOnce() {
        Club club = createClub();
        var start = LocalDateTime.now().plusHours(5);
        Tournament tournament = createTournament(club.getId(), Modalidad.DOBLES, start);
        PlayerPadel player = createPlayer();
        player.setPreferredLocale("ru");
        createConfirmedRegistration(tournament, player);

        scheduler.sendPairTournamentReminders();
        scheduler.sendPairTournamentReminders();

        Tournament reloaded = tournamentRepository.findById(tournament.getId()).orElseThrow();
        assertThat(reloaded.getPairReminderSentAt()).isNotNull();
        verify(emailService).sendPairTournamentReminderEmail(
                player.getEmail(), player.getNombre(), club.getNombre(), club.getDireccion(),
                start.format(DateTimeFormatter.ofPattern("HH:mm")), tournament.getId(), false, Locale.forLanguageTag("ru"));
    }

    @Test
    void plantillaDeEmail_seRenderizaSinErrores() {
        Context context = new Context(new java.util.Locale("es"));
        context.setVariable("playerName", "Juan");
        context.setVariable("clubName", "Club Padel Central");
        context.setVariable("direccion", "Av. Siempre Viva 742");
        context.setVariable("hora", "18:30");
        context.setVariable("eventUrl", "https://1-padel.com/torneo/42");
        context.setVariable("year", 2026);

        String html = templateEngine.process("email/pair-tournament-reminder", context);

        assertThat(html).contains("Club Padel Central", "Av. Siempre Viva 742", "18:30",
                "Les pedimos llegar 15 minutos antes", "avisale a tu compañero",
                "https://1-padel.com/torneo/42", "Ver evento", "Seguí el torneo en vivo");
    }

    @Test
    void plantillaDeEmail_americanoEquipos_pideAvisarAlOrganizadorYAlCompanero() {
        Context context = new Context(java.util.Locale.forLanguageTag("es"));
        context.setVariable("teamAmericano", true);
        context.setVariable("eventUrl", "https://1-padel.com/torneo/42");
        context.setVariable("year", 2026);

        String html = templateEngine.process("email/pair-tournament-reminder", context);

        assertThat(html).contains("Les pedimos llegar 15 minutos antes",
                "avisales cuanto antes al organizador y a tu compañero");
    }

    @Test
    void plantillaDeEmail_botonSeLocalizaSegunIdiomaDelJugador() {
        Context context = new Context(new java.util.Locale("ru"));
        context.setVariable("playerName", "Ivan");
        context.setVariable("clubName", "Club Padel Central");
        context.setVariable("direccion", "Av. Siempre Viva 742");
        context.setVariable("hora", "18:30");
        context.setVariable("eventUrl", "https://1-padel.com/torneo/42");
        context.setVariable("year", 2026);

        String html = templateEngine.process("email/pair-tournament-reminder", context);

        assertThat(html).contains("Открыть мероприятие", "Следите за турниром в реальном времени",
                "https://1-padel.com/torneo/42")
                // Текст самого письма (приветствие, адрес, предупреждение) остаётся испанским —
                // локализуется только кнопка-ссылка.
                .contains("Les pedimos llegar 15 minutos antes");
    }

    @Test
    void torneoIndividual_enVentanaDe5h_noSeMarca() {
        Club club = createClub();
        Tournament tournament = createTournament(club.getId(), Modalidad.INDIVIDUAL, LocalDateTime.now().plusHours(5));
        PlayerPadel player = createPlayer();
        createConfirmedRegistration(tournament, player);

        scheduler.sendPairTournamentReminders();

        Tournament reloaded = tournamentRepository.findById(tournament.getId()).orElseThrow();
        assertThat(reloaded.getPairReminderSentAt()).isNull();
    }

    @Test
    void torneoDobles_fueraDeLaVentana_noSeMarca() {
        Club club = createClub();
        Tournament tournamentPronto = createTournament(club.getId(), Modalidad.DOBLES, LocalDateTime.now().plusHours(1));
        Tournament tournamentLejos = createTournament(club.getId(), Modalidad.DOBLES, LocalDateTime.now().plusHours(10));

        scheduler.sendPairTournamentReminders();

        assertThat(tournamentRepository.findById(tournamentPronto.getId()).orElseThrow().getPairReminderSentAt()).isNull();
        assertThat(tournamentRepository.findById(tournamentLejos.getId()).orElseThrow().getPairReminderSentAt()).isNull();
    }

    @Test
    void torneoDobles_sinJugadoresConfirmados_seMarcaComoProcesadoSinError() {
        Club club = createClub();
        Tournament tournament = createTournament(club.getId(), Modalidad.DOBLES, LocalDateTime.now().plusHours(5));

        scheduler.sendPairTournamentReminders();

        Tournament reloaded = tournamentRepository.findById(tournament.getId()).orElseThrow();
        assertThat(reloaded.getPairReminderSentAt()).isNotNull();
    }

    @Test
    void torneoYaMarcado_noSeReenviaAunqueSigaEnVentana() {
        Club club = createClub();
        Tournament tournament = createTournament(club.getId(), Modalidad.DOBLES, LocalDateTime.now().plusHours(5));
        LocalDateTime yaEnviadoEn = LocalDateTime.now().minusDays(1);
        tournament.setPairReminderSentAt(yaEnviadoEn);
        tournamentRepository.save(tournament);

        scheduler.sendPairTournamentReminders();

        Tournament reloaded = tournamentRepository.findById(tournament.getId()).orElseThrow();
        assertThat(reloaded.getPairReminderSentAt()).isEqualToIgnoringNanos(yaEnviadoEn);
    }

    @Test
    void torneoYaMarcado_yLuegoEditado_noSeReenvia() {
        Club club = createClub();
        Tournament tournament = createTournament(club.getId(), Modalidad.DOBLES, LocalDateTime.now().plusHours(5));
        LocalDateTime yaEnviadoEn = LocalDateTime.now().minusDays(1);
        tournament.setPairReminderSentAt(yaEnviadoEn);
        tournamentRepository.save(tournament);

        // Simula edición del torneo (cambia hora de inicio) después del primer envío,
        // pero sigue dentro de la ventana de 5h.
        LocalDateTime nuevoInicio = LocalDateTime.now().plusHours(5).plusMinutes(5);
        tournament.setFechaInicio(nuevoInicio.toLocalDate());
        tournament.setHoraInicio(nuevoInicio.toLocalTime());
        tournamentRepository.save(tournament);

        scheduler.sendPairTournamentReminders();

        Tournament reloaded = tournamentRepository.findById(tournament.getId()).orElseThrow();
        assertThat(reloaded.getPairReminderSentAt()).isEqualToIgnoringNanos(yaEnviadoEn);
    }

    private Club createClub() {
        return clubRepository.save(Club.builder()
                .nombre("Club " + UUID.randomUUID())
                .direccion("Av. Test 123")
                .isActive(true)
                .build());
    }

    private PlayerPadel createPlayer() {
        String suffix = "LFPT437-" + UUID.randomUUID();
        return playerRepository.save(PlayerPadel.builder()
                .nombre("Test")
                .apellido("Player")
                .email(suffix + "@example.com")
                .passwordHash("$2b$12$test")
                .activo(true)
                .emailConfirmado(true)
                .oauth2User(false)
                .preferredLocale("es")
                .nivelJugador(Nivel.C9)
                .build());
    }

    private Tournament createTournament(Long clubId, Modalidad modalidad, LocalDateTime inicio) {
        String suffix = "LFPT437-" + UUID.randomUUID();
        return tournamentRepository.save(Tournament.builder()
                .clubId(clubId)
                .nombre("Torneo " + suffix)
                .fechaInicio(inicio.toLocalDate())
                .horaInicio(inicio.toLocalTime())
                .generoFormato(GenderFormat.MIXTO)
                .categoriaNivel(Nivel.C7)
                .tipo(TournamentType.CANCHA_ABIERTA)
                .modalidad(modalidad)
                .cupoMax(8)
                .precio(BigDecimal.ZERO)
                .estado(TournamentStatus.REGISTRO_ABIERTO)
                .contactoOrganizador("test@example.com")
                .isActive(true)
                .build());
    }

    private TournamentRegistration createConfirmedRegistration(Tournament tournament, PlayerPadel player) {
        return registrationRepository.save(TournamentRegistration.builder()
                .tournament(tournament)
                .player(player)
                .status(RegistrationStatus.CONFIRMED)
                .build());
    }
}
