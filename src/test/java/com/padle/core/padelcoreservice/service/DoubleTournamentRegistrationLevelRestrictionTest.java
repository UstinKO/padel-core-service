package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerContacts;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.PairMembershipCommand;
import com.padle.core.application.registration.PairRegistrationCommand;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.PairProposalResponses;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.persistence.identity.PlayerProfileMapper;
import com.padle.core.persistence.tournament.TournamentStorageMapper;
import org.mapstruct.factory.Mappers;
import com.padle.core.padelcoreservice.dto.PartnerRegistrationDto;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.exception.PlayerLevelRequiredException;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.mapper.TournamentRegistrationMapper;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Проверка уровня в точках самостоятельной регистрации {@link DoubleTournamentRegistrationService}
 * (регистрация пары с уже существующим партнёром и соло-регистрация). Чистая логика —
 * в {@link TournamentLevelPolicyTest}.
 */
@ExtendWith(MockitoExtension.class)
class DoubleTournamentRegistrationLevelRestrictionTest {

    private static final long TOURNAMENT_ID = 1L;
    private static final long MAIN_PLAYER_ID = 2L;
    private static final long PARTNER_ID = 3L;

    @Mock private PlayerProfiles players;
    @Mock private PlayerContacts contacts;
    @Mock private PairRegistrations pairs;
    @Mock private TournamentRegistrations registrations;
    @Mock private TournamentRegistrationMapper registrationMapper;
    @Mock private TournamentNotificationService notificationService;
    @Mock private EmailService emailService;
    @Mock private TournamentCardStore tournaments;
    @Mock private TournamentService tournamentService;
    @Mock private MessageSource messageSource;
    @Mock private PasswordEncoder passwordEncoder;

    @Mock private ParticipationRequests participationRequests;
    @Mock private PairProposalResponses proposalResponses;
    @Mock private PairTermsService pairTerms;
    @Mock private RegistrationCancellationService cancellations;

    private static final PlayerProfileMapper PROFILES = Mappers.getMapper(PlayerProfileMapper.class);

    private DoubleTournamentRegistrationService service;

    private TournamentDto tournamentDto;
    private PlayerPadel mainPlayer;

    @BeforeEach
    void setUp() {
        var command = new PairRegistrationCommand(tournaments, registrations, pairs, proposalResponses);
        service = new DoubleTournamentRegistrationService(cancellations, players, contacts, pairs, registrations,
                command, new PairMembershipCommand(pairs), registrationMapper, notificationService, emailService, tournaments, pairTerms,
                participationRequests, proposalResponses, null, messageSource, tournamentService, null, passwordEncoder);
        tournamentDto = TournamentDto.builder()
                .id(TOURNAMENT_ID)
                .modalidad(Modalidad.DOBLES)
                .estado(TournamentStatus.REGISTRO_ABIERTO)
                .tipo(TournamentType.AMERICANO_TEAMS)
                .categoriaNivel(Nivel.C6.name())
                .cupoMax(16)
                .build();

        when(tournaments.lock(TOURNAMENT_ID)).thenAnswer(invocation -> Optional.of(
                TournamentStorageMapper.INSTANCE.snapshot(Tournament.builder().id(TOURNAMENT_ID)
                        .modalidad(tournamentDto.getModalidad()).estado(tournamentDto.getEstado())
                        .cupoMax(tournamentDto.getCupoMax()).fechaInicio(java.time.LocalDate.now())
                        .horaInicio(java.time.LocalTime.NOON).build())));

        mainPlayer = PlayerPadel.builder()
                .id(MAIN_PLAYER_ID)
                .email("main@example.com")
                .nivelJugador(Nivel.C6) // dentro de rango para el torneo — aísla el chequeo del partner
                .build();

        when(players.findById(MAIN_PLAYER_ID)).thenAnswer(invocation -> Optional.of(PROFILES.toProfile(mainPlayer)));
    }

    @Test
    void jugadorPrincipalFueraDeRango_bloqueaAntesDeBuscarCompanero() {
        mainPlayer.setNivelJugador(Nivel.C9); // C9 vs C6 — demasiado lejos

        PartnerRegistrationDto partnerDto = new PartnerRegistrationDto();
        partnerDto.setNombre("Pareja");
        partnerDto.setApellido("Invitada");
        partnerDto.setEmail("partner@example.com");

        when(messageSource.getMessage(eq("tournament.register.level_mismatch"), any(), any(Locale.class)))
                .thenReturn("nivel lejano");

        assertThatThrownBy(() -> service.registerForDoubleTournament(tournamentDto, MAIN_PLAYER_ID, partnerDto))
                .isInstanceOf(TournamentRegistrationException.class)
                .isNotInstanceOf(PlayerLevelRequiredException.class);

        org.mockito.Mockito.verifyNoInteractions(pairs);
    }

    @Test
    void companeroExistenteFueraDeRango_bloqueaAntesDeRegistrar() {
        PlayerPadel partner = PlayerPadel.builder()
                .id(PARTNER_ID)
                .activo(true)
                .email("partner@example.com")
                .nivelJugador(Nivel.C9) // C9 vs C6 — demasiado lejos
                .build();

        PartnerRegistrationDto partnerDto = new PartnerRegistrationDto();
        partnerDto.setNombre("Pareja");
        partnerDto.setApellido("Existente");
        partnerDto.setExistingUserId(PARTNER_ID);

        when(players.findById(PARTNER_ID)).thenReturn(Optional.of(PROFILES.toProfile(partner)));
        assertThatThrownBy(() -> service.registerForDoubleTournament(tournamentDto, MAIN_PLAYER_ID, partnerDto))
                .hasMessage("PARTNER_LEVEL_MISMATCH");
    }

    @Test
    void selectedPartnerWithoutLevelDoesNotAskTheBookerToUpdateTheirProfile() {
        var partner = PlayerPadel.builder().id(PARTNER_ID).activo(true).email("guest.qa@1padel.guest")
                .nivelJugador(Nivel.SIN_ESPECIFICAR).build();
        when(players.findById(PARTNER_ID)).thenReturn(Optional.of(PROFILES.toProfile(partner)));

        assertThatThrownBy(() -> service.registerForDoubleTournament(tournamentDto, MAIN_PLAYER_ID,
                PartnerRegistrationDto.builder().existingUserId(PARTNER_ID).build()))
                .isInstanceOf(com.padle.core.padelcoreservice.exception.PairRegistrationException.class)
                .hasMessage("PARTNER_LEVEL_REQUIRED");
        org.mockito.Mockito.verifyNoInteractions(tournamentService, notificationService);
    }

    @Test
    void missingSelectedPartnerDoesNotCreateAnotherPlayer() {
        assertThatThrownBy(() -> service.registerForDoubleTournament(tournamentDto, MAIN_PLAYER_ID,
                PartnerRegistrationDto.builder().existingUserId(PARTNER_ID).build()))
                .isInstanceOf(com.padle.core.padelcoreservice.exception.PairRegistrationException.class)
                .hasMessage("PARTNER_NOT_FOUND");
        org.mockito.Mockito.verify(players, org.mockito.Mockito.never()).createUnconfirmed(any());
        org.mockito.Mockito.verifyNoInteractions(tournamentService, notificationService);
    }

    @Test
    void companeroSinCuenta_noBloqueaPorNivel_seRegistraDeInmediatoConNivelSinEspecificar() {
        // Без existingUserId и без email/телефона, совпадающего с каким-либо игроком —
        // findPartner не находит аккаунт, уровня партнёра ещё нет (SIN_ESPECIFICAR присваивается
        // при создании аккаунта в registerWithNewPartner, пара регистрируется сразу, без ожидания
        // подтверждения) — этот вызов не должен бросать PlayerLevelRequiredException/level_mismatch
        // из-за партнёра.
        PartnerRegistrationDto partnerDto = new PartnerRegistrationDto();
        partnerDto.setNombre("Pareja");
        partnerDto.setApellido("Nueva");
        partnerDto.setTelefono("+5492222222222");
        partnerDto.setEmail("nueva-pareja@example.com");

        when(players.findByEmail("nueva-pareja@example.com")).thenReturn(Optional.empty());
        // findPartnerByContact использует нормализованный поиск по телефону/Telegram.
        when(contacts.findByNormalizedTelefono(any())).thenReturn(Optional.empty());
        when(players.createUnconfirmed(any())).thenAnswer(invocation -> {
            PlayerProfiles.NewPlayer candidate = invocation.getArgument(0);
            var row = PROFILES.toEntity(candidate);
            row.setId(4L);
            row.setEmailConfirmado(false);
            return PROFILES.toProfile(row);
        });
        when(pairs.saveOrReactivate(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(registrationMapper.toDto(any())).thenReturn(null);

        // No debe lanzar ninguna excepción relacionada con nivel (puede completar el registro)
        service.registerForDoubleTournament(tournamentDto, MAIN_PLAYER_ID, partnerDto);
    }

    @Test
    void registroSolo_jugadorFueraDeRango_bloquea() {
        Tournament tournament = Tournament.builder()
                .id(TOURNAMENT_ID)
                .modalidad(Modalidad.DOBLES)
                .estado(TournamentStatus.REGISTRO_ABIERTO)
                .tipo(TournamentType.AMERICANO_TEAMS)
                .categoriaNivel(Nivel.C6)
                .fechaInicio(LocalDate.now().plusDays(7))
                .horaInicio(java.time.LocalTime.NOON)
                .cupoMax(16)
                .build();
        mainPlayer.setNivelJugador(Nivel.C9);

        when(tournaments.lock(TOURNAMENT_ID)).thenReturn(Optional.of(TournamentStorageMapper.INSTANCE.snapshot(tournament)));
        when(messageSource.getMessage(eq("tournament.register.level_mismatch"), any(), any(Locale.class)))
                .thenReturn("nivel lejano");

        com.padle.core.padelcoreservice.dto.SoloDoubleRegistrationDto dto =
                new com.padle.core.padelcoreservice.dto.SoloDoubleRegistrationDto();
        dto.setSoloType("SEARCH");

        assertThatThrownBy(() -> service.registerSoloForDoubleTournament(TOURNAMENT_ID, MAIN_PLAYER_ID, dto))
                .isInstanceOf(TournamentRegistrationException.class);

        org.mockito.Mockito.verifyNoInteractions(pairs);
    }
}
