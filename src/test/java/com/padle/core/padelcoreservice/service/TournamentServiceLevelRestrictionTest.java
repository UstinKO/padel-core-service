package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.IndividualRegistrationCommand;

import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.Placement;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.exception.PlayerLevelRequiredException;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.mapper.TournamentRegistrationMapper;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerProfileMapperImpl;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentStorageMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.mockito.Mockito.mock;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Проверка уровня в {@link TournamentService#registerPlayer}. Чистая логика покрыта
 * в {@link TournamentLevelPolicyTest}; здесь проверяется только, что сервис вызывает её
 * в правильной точке (до изменения состояния регистрации) и переводит вердикт
 * в ожидаемое исключение.
 */
@ExtendWith(MockitoExtension.class)
class TournamentServiceLevelRestrictionTest {

    private static final long TOURNAMENT_ID = 1L;
    private static final long PLAYER_ID = 2L;

    @Mock private TournamentCardStore tournaments;
    @Mock private TournamentRegistrations registrations;
    @Mock private TournamentRegistrationMapper registrationMapper;
    @Mock private InternalClubReadPort clubReads;
    @Mock private PlayerProfiles profiles;
    @Mock private EmailService emailService;
    @Mock private MessageSource messageSource;
    @Mock private CanchaRegistrationPrices prices;

    private IndividualRegistrationService service;

    private Tournament tournament;
    private PlayerPadel player;

    @BeforeEach
    void setUp() {
        service = new IndividualRegistrationService(tournaments, registrations, new IndividualRegistrationCommand(registrations),
                profiles, clubReads, registrationMapper, null, emailService, messageSource, prices);
        tournament = Tournament.builder()
                .id(TOURNAMENT_ID)
                .modalidad(Modalidad.INDIVIDUAL)
                .estado(TournamentStatus.REGISTRO_ABIERTO)
                .tipo(TournamentType.AMERICANO)
                .categoriaNivel(Nivel.C6)
                .fechaInicio(LocalDate.now().plusDays(7))
                .cupoMax(32)
                .isActive(true)
                .horaInicio(LocalTime.of(18, 0))
                .build();

        player = PlayerPadel.builder()
                .id(PLAYER_ID)
                .telefono("+5491111111111")
                .nivelJugador(Nivel.C8)
                .build();

        when(tournaments.lock(TOURNAMENT_ID)).thenAnswer(call -> Optional.of(TournamentStorageMapper.INSTANCE.snapshot(tournament)));
        when(profiles.findById(PLAYER_ID)).thenAnswer(call -> Optional.of(new PlayerProfileMapperImpl().toProfile(player)));
    }

    @Test
    void jugadorFueraDeRango_bloqueaAntesDeTocarLaRegistracion() {
        // C8 vs C6 (torneo) difieren en 2 categorías — fuera del rango ±1 (ejemplo del cliente)
        when(messageSource.getMessage(eq("tournament.register.level_mismatch"), any(), any(Locale.class)))
                .thenReturn("Tu nivel actual es C8. El registro al torneo de categoría C6 no está disponible.");

        assertThatThrownBy(() -> service.register(TOURNAMENT_ID, PLAYER_ID))
                .isInstanceOf(TournamentRegistrationException.class)
                .isNotInstanceOf(PlayerLevelRequiredException.class)
                .hasMessageContaining("C8")
                .hasMessageContaining("C6");

        // El chequeo de nivel ocurre antes de leer/escribir la inscripción existente
        Mockito.verifyNoInteractions(registrations);
    }

    @Test
    void jugadorSinNivelEspecificado_bloqueaConExcepcionDistinguible() {
        player.setNivelJugador(Nivel.SIN_ESPECIFICAR);
        when(messageSource.getMessage(eq("tournament.register.level_required"), any(), any(Locale.class)))
                .thenReturn("Para inscribirte en este torneo primero tenés que indicar tu nivel en tu perfil.");

        assertThatThrownBy(() -> service.register(TOURNAMENT_ID, PLAYER_ID))
                .isInstanceOf(PlayerLevelRequiredException.class);

        Mockito.verifyNoInteractions(registrations);
    }

    @Test
    void jugadorDentroDeUnaCategoria_seRegistraNormalmente() {
        tournament.setCategoriaNivel(Nivel.C7); // C8 vs C7 — una categoría de diferencia, permitido
        stubSuccessfulRegistration();

        assertThat(service.register(TOURNAMENT_ID, PLAYER_ID)).isNotNull();
    }

    @Test
    void torneoDeFormatoAbierto_noAplicaElChequeoAunqueElNivelEsteLejos() {
        tournament.setTipo(TournamentType.CANCHA_ABIERTA);
        tournament.setCategoriaNivel(Nivel.C6); // seguiría siendo "lejos" de C8, pero CANCHA_ABIERTA está exenta
        stubSuccessfulRegistration();

        assertThat(service.register(TOURNAMENT_ID, PLAYER_ID)).isNotNull();
    }

    private void stubSuccessfulRegistration() {
        var row = mock(View.class);
        when(registrations.register(eq(TOURNAMENT_ID), eq(PLAYER_ID), eq(Placement.confirmed(1)), any()))
                .thenReturn(row);
        when(registrationMapper.toDto(row)).thenReturn(new TournamentRegistrationDto());
    }
}
