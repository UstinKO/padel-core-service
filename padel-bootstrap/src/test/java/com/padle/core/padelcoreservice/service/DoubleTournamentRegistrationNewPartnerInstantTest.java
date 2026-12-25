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
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.padelcoreservice.dto.PartnerRegistrationDto;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.mapper.TournamentRegistrationMapper;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Пара, записанная игроком с партнёром без аккаунта (контакт по телефону/Telegram,
 * без email), регистрируется немедленно — без ожидания email-подтверждения от партнёра или
 * действия координатора. Статус пары определяется занятостью турнира (CONFIRMED/WAITLIST),
 * как и для уже существующего партнёра — без отдельного промежуточного состояния.
 */
@ExtendWith(MockitoExtension.class)
class DoubleTournamentRegistrationNewPartnerInstantTest {

    private static final long TOURNAMENT_ID = 1L;
    private static final long MAIN_PLAYER_ID = 2L;

    @Mock private PlayerProfiles players;
    @Mock private PlayerContacts contacts;
    @Mock private PairRegistrations pairs;
    @Mock private TournamentRegistrations registrations;
    @Mock private TournamentRegistrationMapper registrationMapper;
    @Mock private TournamentNotificationService notificationService;
    @Mock private EmailService emailService;
    @Mock private TournamentCardStore tournaments;
    @Mock private MessageSource messageSource;
    @Mock private TournamentService tournamentService;
    @Mock private InternalClubReadPort clubReads;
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
                participationRequests, proposalResponses, null, messageSource, tournamentService, clubReads, passwordEncoder);
        tournamentDto = TournamentDto.builder()
                .id(TOURNAMENT_ID)
                .modalidad(Modalidad.DOBLES)
                .estado(TournamentStatus.REGISTRO_ABIERTO)
                .tipo(TournamentType.AMERICANO_TEAMS)
                .categoriaNivel(Nivel.TODOS.name())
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
                .nombre("Principal")
                .nivelJugador(Nivel.C6)
                .build();

        when(players.findById(MAIN_PLAYER_ID)).thenReturn(Optional.of(PROFILES.toProfile(mainPlayer)));
        org.mockito.Mockito.lenient().when(players.findByEmail(any())).thenReturn(Optional.empty());
        // findPartnerByContact решает, переиспользовать существующего игрока или создать нового,
        // по нормализованным поискам (не findByTelefono).
        org.mockito.Mockito.lenient().when(contacts.findByNormalizedTelefono(any()))
                .thenReturn(Optional.empty());
        org.mockito.Mockito.lenient().when(contacts.findByNormalizedTelegramUsername(any()))
                .thenReturn(Optional.empty());
        when(pairs.forPlayer(eq(TOURNAMENT_ID), anyLong()))
                .thenReturn(Optional.empty());
        org.mockito.Mockito.lenient().when(registrationMapper.toDto(any())).thenReturn(null);
    }

    @Test
    void parejaConCompaneroSinCuenta_haySlot_quedaConfirmadaDeInmediatoConTelegram() {
        when(tournaments.occupiedPairCount(TOURNAMENT_ID)).thenReturn(0L);
        when(players.createUnconfirmed(any())).thenAnswer(invocation -> {
            PlayerProfiles.NewPlayer candidate = invocation.getArgument(0);
            var row = PROFILES.toEntity(candidate);
            row.setId(4L);
            row.setEmailConfirmado(false);
            return PROFILES.toProfile(row);
        });
        when(pairs.saveOrReactivate(any())).thenAnswer(invocation -> invocation.getArgument(0));

        PartnerRegistrationDto partnerDto = new PartnerRegistrationDto();
        partnerDto.setNombre("Pareja");
        partnerDto.setApellido("Nueva");
        partnerDto.setTelefono("+5492222222222");
        partnerDto.setTelegramUsername("pareja_tg");

        service.registerForDoubleTournament(tournamentDto, MAIN_PLAYER_ID, partnerDto);

        ArgumentCaptor<PlayerProfiles.NewPlayer> playerCaptor = ArgumentCaptor.forClass(PlayerProfiles.NewPlayer.class);
        verify(players).createUnconfirmed(playerCaptor.capture());
        var createdPartner = playerCaptor.getValue();
        // Всегда сохраняется с лидирующим '@' (тот же формат, что
        // PlayerContactController.updateContact), даже если пользователь ввёл без него.
        assertThat(createdPartner.telegramUsername()).isEqualTo("@pareja_tg");
        assertThat(createdPartner.nivelJugador()).isEqualTo(Nivel.SIN_ESPECIFICAR);

        ArgumentCaptor<PairRegistration> regCaptor = ArgumentCaptor.forClass(PairRegistration.class);
        verify(pairs, times(2)).saveOrReactivate(regCaptor.capture());
        List<PairRegistration> saved = regCaptor.getAllValues();

        // Обе регистрации (основного игрока и партнёра) сразу CONFIRMED — без ожидания
        assertThat(saved).allSatisfy(reg -> {
            assertThat(reg.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
            assertThat(reg.getPartnerRegistrationToken()).isNull();
            assertThat(reg.getPairBookingId()).isNotNull();
            assertThat(reg.getPairBookedBy()).isEqualTo(MAIN_PLAYER_ID);
        });
        assertThat(saved.stream().map(PairRegistration::getPairBookingId).distinct()).hasSize(1);

        PairRegistration mainRegistration = saved.stream()
                .filter(reg -> Long.valueOf(MAIN_PLAYER_ID).equals(reg.getPlayer().id()))
                .findFirst().orElseThrow();
        assertThat(mainRegistration.getPartnerTelegram()).isEqualTo("@pareja_tg");
    }

    @Test
    void parejaConCompaneroSinCuenta_sinSlots_quedaEnListaDeEsperaDeInmediato() {
        when(tournaments.occupiedPairCount(TOURNAMENT_ID)).thenReturn(16L); // cupoMax=16, lleno
        when(registrations.nextWaitlistPosition(TOURNAMENT_ID)).thenReturn(1);
        when(players.createUnconfirmed(any())).thenAnswer(invocation -> {
            PlayerProfiles.NewPlayer candidate = invocation.getArgument(0);
            var row = PROFILES.toEntity(candidate);
            row.setId(4L);
            row.setEmailConfirmado(false);
            return PROFILES.toProfile(row);
        });
        when(pairs.saveOrReactivate(any())).thenAnswer(invocation -> invocation.getArgument(0));

        PartnerRegistrationDto partnerDto = new PartnerRegistrationDto();
        partnerDto.setNombre("Pareja");
        partnerDto.setApellido("Nueva");
        partnerDto.setTelefono("+5492222222222");

        service.registerForDoubleTournament(tournamentDto, MAIN_PLAYER_ID, partnerDto);

        ArgumentCaptor<PairRegistration> regCaptor = ArgumentCaptor.forClass(PairRegistration.class);
        verify(pairs, times(2)).saveOrReactivate(regCaptor.capture());

        assertThat(regCaptor.getAllValues())
                .allSatisfy(reg -> assertThat(reg.getStatus()).isEqualTo(RegistrationStatus.WAITLIST));
    }

    @Test
    void telefonoCoincideConJugadorExistente_reutilizaEnLugarDeCrearDuplicado() {
        // Даже если телефон пришёл в формате, отличном от сохранённого, нормализованное
        // сравнение (findByNormalizedTelefono) находит существующего игрока и переиспользует
        // его как партнёра — вместо создания нового аккаунта или ошибки.
        PlayerPadel existingPartner = PlayerPadel.builder()
                .id(99L)
                .nombre("Ya")
                .apellido("Existe")
                .telefono("+5492222222222")
                .nivelJugador(Nivel.C6)
                .build();
        when(contacts.findByNormalizedTelefono(any())).thenReturn(Optional.of(PROFILES.toProfile(existingPartner)));
        when(tournaments.occupiedPairCount(TOURNAMENT_ID)).thenReturn(0L);
        when(pairs.saveOrReactivate(any())).thenAnswer(invocation -> invocation.getArgument(0));

        PartnerRegistrationDto partnerDto = new PartnerRegistrationDto();
        partnerDto.setNombre("Pareja");
        partnerDto.setApellido("Nueva");
        partnerDto.setTelefono("011 2222-2222"); // mismo número, formato distinto

        service.registerForDoubleTournament(tournamentDto, MAIN_PLAYER_ID, partnerDto);

        verify(players, org.mockito.Mockito.never()).createUnconfirmed(any());
    }

    @Test
    void telegramCoincideConJugadorExistente_reutilizaEnLugarDeCrearDuplicado() {
        // Новый партнёр с совпадающим Telegram тоже проверяется до создания аккаунта:
        // findPartnerByContact ищет и по нормализованному Telegram (без '@', без учёта
        // регистра).
        PlayerPadel existingPartner = PlayerPadel.builder()
                .id(77L)
                .nombre("Ya")
                .apellido("Existe")
                .telegramUsername("@Ivan_Petrov")
                .nivelJugador(Nivel.C6)
                .build();
        when(contacts.findByNormalizedTelegramUsername(any())).thenReturn(Optional.of(PROFILES.toProfile(existingPartner)));
        when(tournaments.occupiedPairCount(TOURNAMENT_ID)).thenReturn(0L);
        when(pairs.saveOrReactivate(any())).thenAnswer(invocation -> invocation.getArgument(0));

        PartnerRegistrationDto partnerDto = new PartnerRegistrationDto();
        partnerDto.setNombre("Pareja");
        partnerDto.setApellido("Nueva");
        partnerDto.setTelegramUsername("ivan_petrov"); // sin '@', minúsculas

        service.registerForDoubleTournament(tournamentDto, MAIN_PLAYER_ID, partnerDto);

        verify(players, org.mockito.Mockito.never()).createUnconfirmed(any());
    }
}
