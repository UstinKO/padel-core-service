package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerContacts;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.CancellationHistory.Candidate;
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
import com.padle.core.web.registration.ReserveActions.Preview;
import com.padle.core.padelcoreservice.dto.SoloDoubleRegistrationDto;
import com.padle.core.application.registration.TournamentRegistrationException;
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
import java.util.List;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Перевод "Agrega compañero luego" в резерв по точному дедлайну (старт - 24ч),
 * возврат в основной состав с учётом очерёдности резерва, self-service действия по токену.
 */
@ExtendWith(MockitoExtension.class)
class DoubleTournamentRegistrationReserveTest {

    private static final long TOURNAMENT_ID = 1L;
    private static final long PLAYER_ID = 2L;
    private static final long PARTNER_ID = 3L;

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

    @Mock private ParticipationRequests participationRequests;
    @Mock private PairProposalResponses proposalResponses;
    @Mock private PairTermsService pairTerms;
    @Mock private RegistrationCancellationService cancellations;

    private static final PlayerProfileMapper PROFILES = Mappers.getMapper(PlayerProfileMapper.class);

    private DoubleTournamentRegistrationService service;

    private PlayerPadel player;

    @BeforeEach
    void setUp() {
        var command = new PairRegistrationCommand(tournaments, registrations, pairs, proposalResponses);
        service = new DoubleTournamentRegistrationService(cancellations, players, contacts, pairs, registrations,
                command, new PairMembershipCommand(pairs), registrationMapper, notificationService, emailService, tournaments, pairTerms,
                participationRequests, proposalResponses, null, messageSource, tournamentService, clubReads, null);
        player = PlayerPadel.builder()
                .id(PLAYER_ID)
                .email("player@example.com")
                .nombre("Jugador")
                .nivelJugador(Nivel.C6)
                .build();
    }

    private Tournament tournamentStartingIn(long hoursFromNow) {
        var now = java.time.LocalDateTime.now().plusHours(hoursFromNow);
        return Tournament.builder()
                .id(TOURNAMENT_ID)
                .modalidad(Modalidad.DOBLES)
                .estado(TournamentStatus.REGISTRO_ABIERTO)
                .tipo(TournamentType.AMERICANO_TEAMS)
                .categoriaNivel(Nivel.TODOS)
                .cupoMax(16)
                .fechaInicio(now.toLocalDate())
                .horaInicio(now.toLocalTime())
                .build();
    }

    @Test
    void registrarSolo_despuesDelPlazo_quedaEnReservaIncompleta() {
        Tournament tournament = tournamentStartingIn(1); // старт через 1ч → дедлайн (старт-24ч) давно прошёл
        when(tournaments.lock(TOURNAMENT_ID)).thenReturn(Optional.of(TournamentStorageMapper.INSTANCE.snapshot(tournament)));
        when(players.findById(PLAYER_ID)).thenReturn(Optional.of(PROFILES.toProfile(player)));
        when(pairs.forPlayer(TOURNAMENT_ID, PLAYER_ID)).thenReturn(Optional.empty());
        when(pairs.saveOrReactivate(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(registrationMapper.toDto(any())).thenReturn(null);

        SoloDoubleRegistrationDto dto = new SoloDoubleRegistrationDto();
        dto.setSoloType("ADD_LATER");

        service.registerSoloForDoubleTournament(TOURNAMENT_ID, PLAYER_ID, dto);

        ArgumentCaptor<PairRegistration> captor = ArgumentCaptor.forClass(PairRegistration.class);
        verify(pairs).saveOrReactivate(captor.capture());
        PairRegistration saved = captor.getValue();

        assertThat(saved.getStatus()).isEqualTo(RegistrationStatus.SOLO_ADD_LATER);
        assertThat(saved.getWaitlistPosition()).isNull();
        assertThat(saved.getPartnerActionToken()).isNotBlank();

        verify(emailService).sendPartnerReserveEmail(
                eq(player.getEmail()), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void registrarSolo_antesDelPlazo_quedaEnReservaIncompleta() {
        Tournament tournament = tournamentStartingIn(72); // старт en 72ч → дедлайн aún no llegó
        when(tournaments.lock(TOURNAMENT_ID)).thenReturn(Optional.of(TournamentStorageMapper.INSTANCE.snapshot(tournament)));
        when(players.findById(PLAYER_ID)).thenReturn(Optional.of(PROFILES.toProfile(player)));
        when(pairs.forPlayer(TOURNAMENT_ID, PLAYER_ID)).thenReturn(Optional.empty());
        when(pairs.saveOrReactivate(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(registrationMapper.toDto(any())).thenReturn(null);

        SoloDoubleRegistrationDto dto = new SoloDoubleRegistrationDto();
        dto.setSoloType("ADD_LATER");

        service.registerSoloForDoubleTournament(TOURNAMENT_ID, PLAYER_ID, dto);

        ArgumentCaptor<PairRegistration> captor = ArgumentCaptor.forClass(PairRegistration.class);
        verify(pairs).saveOrReactivate(captor.capture());
        PairRegistration saved = captor.getValue();

        assertThat(saved.getStatus()).isEqualTo(RegistrationStatus.SOLO_ADD_LATER);
        assertThat(saved.getWaitlistPosition()).isNull();
        assertThat(saved.getPartnerActionToken()).isNotBlank();

        verify(emailService).sendPartnerReserveEmail(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void addPartner_antesDeDeadline_delegaElProcesamientoDeLaReserva() {
        Tournament tournament = tournamentStartingIn(72);
        when(tournaments.lock(TOURNAMENT_ID)).thenReturn(Optional.of(TournamentStorageMapper.INSTANCE.snapshot(tournament)));
        PlayerPadel partner = PlayerPadel.builder().id(PARTNER_ID).email("partner@example.com").nombre("Pareja")
                .nivelJugador(Nivel.C6).build();
        PairRegistration soloReg = PairRegistration.builder()
                .id(10L).tournament(TournamentStorageMapper.INSTANCE.snapshot(tournament)).player(PROFILES.toProfile(player))
                .status(RegistrationStatus.SOLO_ADD_LATER).isActive(true).isDoubleRegistration(false)
                .build();

        when(pairs.forPlayer(TOURNAMENT_ID, PLAYER_ID)).thenReturn(Optional.of(soloReg));
        when(players.findByEmail("partner@example.com")).thenReturn(Optional.of(PROFILES.toProfile(partner)));
        when(pairs.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(pairs.find(10L)).thenReturn(Optional.of(soloReg));
        when(pairs.saveOrReactivate(any())).thenAnswer(invocation -> {
            PairRegistration candidate = invocation.getArgument(0);
            return PairRegistration.builder().id(11L).tournament(candidate.getTournament())
                    .player(candidate.getPlayer()).partner(candidate.getPartner()).status(candidate.getStatus()).build();
        });
        when(pairs.find(11L)).thenReturn(Optional.of(PairRegistration.builder().id(11L)
                .tournament(soloReg.getTournament()).player(PROFILES.toProfile(partner)).status(RegistrationStatus.WAITLIST).build()));
        when(registrationMapper.toDto(any())).thenReturn(null);

        PartnerRegistrationDto partnerDto = new PartnerRegistrationDto();
        partnerDto.setEmail("partner@example.com");

        service.addPartnerToSoloRegistration(TOURNAMENT_ID, PLAYER_ID, partnerDto);

        assertThat(soloReg.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        verify(tournamentService).processWaitlistForTournament(TOURNAMENT_ID);
    }

    @Test
    void addPartner_aSoloSearch_respetaLaReservaSinReinscripcion() {
        Tournament tournament = tournamentStartingIn(72);
        when(tournaments.lock(TOURNAMENT_ID)).thenReturn(Optional.of(TournamentStorageMapper.INSTANCE.snapshot(tournament)));
        PlayerPadel partner = PlayerPadel.builder().id(PARTNER_ID).email("partner@example.com").nombre("Pareja")
                .nivelJugador(Nivel.C6).build();
        PairRegistration soloReg = PairRegistration.builder()
                .id(10L).tournament(TournamentStorageMapper.INSTANCE.snapshot(tournament)).player(PROFILES.toProfile(player))
                .status(RegistrationStatus.SOLO_SEARCH).isActive(true).isDoubleRegistration(false)
                .build();

        when(pairs.forPlayer(TOURNAMENT_ID, PLAYER_ID)).thenReturn(Optional.of(soloReg));
        when(players.findByEmail("partner@example.com")).thenReturn(Optional.of(PROFILES.toProfile(partner)));
        when(pairs.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(pairs.find(10L)).thenReturn(Optional.of(soloReg));
        when(pairs.saveOrReactivate(any())).thenAnswer(invocation -> {
            PairRegistration candidate = invocation.getArgument(0);
            return PairRegistration.builder().id(11L).tournament(candidate.getTournament())
                    .player(candidate.getPlayer()).partner(candidate.getPartner()).status(candidate.getStatus()).build();
        });
        when(pairs.find(11L)).thenReturn(Optional.of(PairRegistration.builder().id(11L)
                .tournament(soloReg.getTournament()).player(PROFILES.toProfile(partner)).status(RegistrationStatus.WAITLIST).build()));
        when(registrationMapper.toDto(any())).thenReturn(null);

        PartnerRegistrationDto partnerDto = new PartnerRegistrationDto();
        partnerDto.setEmail("partner@example.com");

        service.addPartnerToSoloRegistration(TOURNAMENT_ID, PLAYER_ID, partnerDto);

        assertThat(soloReg.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        verify(tournamentService).processWaitlistForTournament(TOURNAMENT_ID);
    }

    @Test
    void addPartner_despuesDeReserva_encolaYDelegaElProcesamientoDeLaWaitlist() {
        Tournament tournament = tournamentStartingIn(2);
        when(tournaments.lock(TOURNAMENT_ID)).thenReturn(Optional.of(TournamentStorageMapper.INSTANCE.snapshot(tournament)));
        PlayerPadel partner = PlayerPadel.builder().id(PARTNER_ID).email("partner@example.com").nombre("Pareja")
                .nivelJugador(Nivel.C6).build();
        PairRegistration soloReg = PairRegistration.builder()
                .id(10L).tournament(TournamentStorageMapper.INSTANCE.snapshot(tournament)).player(PROFILES.toProfile(player))
                .status(RegistrationStatus.WAITLIST).isActive(true).isDoubleRegistration(false)
                .waitlistPosition(1).partnerActionToken("PAT_X").build();

        when(pairs.forPlayer(TOURNAMENT_ID, PLAYER_ID)).thenReturn(Optional.of(soloReg));
        when(players.findByEmail("partner@example.com")).thenReturn(Optional.of(PROFILES.toProfile(partner)));
        when(registrations.nextWaitlistPosition(TOURNAMENT_ID)).thenReturn(6);
        when(pairs.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(pairs.find(10L)).thenReturn(Optional.of(soloReg));
        when(pairs.saveOrReactivate(any())).thenAnswer(invocation -> {
            PairRegistration candidate = invocation.getArgument(0);
            return PairRegistration.builder().id(11L).tournament(candidate.getTournament())
                    .player(candidate.getPlayer()).partner(candidate.getPartner()).status(candidate.getStatus()).build();
        });
        when(pairs.find(11L)).thenReturn(Optional.of(PairRegistration.builder().id(11L)
                .tournament(soloReg.getTournament()).player(PROFILES.toProfile(partner)).status(RegistrationStatus.WAITLIST).build()));
        when(registrationMapper.toDto(any())).thenReturn(null);

        PartnerRegistrationDto partnerDto = new PartnerRegistrationDto();
        partnerDto.setEmail("partner@example.com");

        service.addPartnerToSoloRegistration(TOURNAMENT_ID, PLAYER_ID, partnerDto);

        assertThat(soloReg.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        assertThat(soloReg.getQueuedAt()).isNotNull();
        verify(tournamentService, times(1)).processWaitlistForTournament(TOURNAMENT_ID);
    }

    @Test
    void addPartner_inscripcionYaNoPendiente_lanzaExcepcion() {
        Tournament tournament = tournamentStartingIn(72);
        when(tournaments.lock(TOURNAMENT_ID)).thenReturn(Optional.of(TournamentStorageMapper.INSTANCE.snapshot(tournament)));
        PlayerPadel otherPartner = PlayerPadel.builder().id(99L).build();
        PairRegistration confirmedPairReg = PairRegistration.builder()
                .id(11L).tournament(TournamentStorageMapper.INSTANCE.snapshot(tournament)).player(PROFILES.toProfile(player)).partner(PROFILES.toProfile(otherPartner))
                .status(RegistrationStatus.WAITLIST).isActive(true).isDoubleRegistration(true).build();

        when(pairs.forPlayer(TOURNAMENT_ID, PLAYER_ID)).thenReturn(Optional.of(confirmedPairReg));

        PartnerRegistrationDto partnerDto = new PartnerRegistrationDto();
        partnerDto.setEmail("partner@example.com");

        assertThatThrownBy(() -> service.addPartnerToSoloRegistration(TOURNAMENT_ID, PLAYER_ID, partnerDto))
                .isInstanceOf(TournamentRegistrationException.class);
    }

    @Test
    void confirmarActualidad_tokenValido_noCambiaElEstado() {
        Tournament tournament = tournamentStartingIn(2);
        PairRegistration reg = PairRegistration.builder()
                .id(10L).tournament(TournamentStorageMapper.INSTANCE.snapshot(tournament)).player(PROFILES.toProfile(player))
                .status(RegistrationStatus.WAITLIST).isActive(true).partnerActionToken("PAT_X").build();
        when(pairs.byReserveLink("PAT_X")).thenReturn(Optional.of(reg));

        service.confirmReserveStillActive("PAT_X");

        assertThat(reg.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        assertThat(reg.getIsActive()).isTrue();
    }

    @Test
    void confirmarActualidad_tokenDeInscripcionYaConPareja_lanzaExcepcion() {
        PlayerPadel partner = PlayerPadel.builder().id(PARTNER_ID).build();
        PairRegistration reg = PairRegistration.builder()
                .id(10L).tournament(TournamentStorageMapper.INSTANCE.snapshot(tournamentStartingIn(2))).player(PROFILES.toProfile(player)).partner(PROFILES.toProfile(partner))
                .status(RegistrationStatus.WAITLIST).isActive(true).partnerActionToken("PAT_X").build();
        when(pairs.byReserveLink("PAT_X")).thenReturn(Optional.of(reg));

        assertThatThrownBy(() -> service.confirmReserveStillActive("PAT_X"))
                .isInstanceOf(TournamentRegistrationException.class);
    }

    @Test
    void previsualizarCancelacion_tokenValido_devuelveDatosDelTorneo() {
        Tournament tournament = tournamentStartingIn(2);
        tournament.setNombre("Torneo de prueba");
        PairRegistration reg = PairRegistration.builder()
                .id(10L).tournament(TournamentStorageMapper.INSTANCE.snapshot(tournament)).player(PROFILES.toProfile(player))
                .status(RegistrationStatus.WAITLIST).isActive(true).partnerActionToken("PAT_X").build();
        when(pairs.byReserveLink("PAT_X")).thenReturn(Optional.of(reg));

        when(registrationMapper.toPreview(any())).thenAnswer(invocation ->
                Mappers.getMapper(TournamentRegistrationMapper.class).toPreview(invocation.getArgument(0)));
        Preview preview = service.previewReserveCancellation("PAT_X");

        assertThat(preview.tournamentName()).isEqualTo("Torneo de prueba");
    }

    @Test
    void cancelarPorToken_inscripcionPendiente_laCancela() {
        PairRegistration reg = PairRegistration.builder()
                .id(10L).tournament(TournamentStorageMapper.INSTANCE.snapshot(tournamentStartingIn(2))).player(PROFILES.toProfile(player))
                .status(RegistrationStatus.WAITLIST).isActive(true).partnerActionToken("PAT_X").build();
        when(pairs.byReserveLink("PAT_X")).thenReturn(Optional.of(reg));

        when(pairs.tournamentForReserveLink("PAT_X")).thenReturn(Optional.of(TOURNAMENT_ID));
        when(tournaments.lock(TOURNAMENT_ID)).thenReturn(Optional.of(reg.getTournament()));
        service.cancelReserveByToken("PAT_X");

        verify(cancellations).cancel(eq(List.of(Candidate.from(reg.view()))), any(), eq("No puede participar (desde email)"));
        verify(emailService).sendRegistrationCancelledEmail(
                eq(player.getEmail()), eq(player.getNombre()), any(), any(), any(), any(), isNull(), any());
    }

    @Test
    void cancelarPorToken_yaCancelada_esIdempotenteNoLanza() {
        PairRegistration reg = PairRegistration.builder()
                .id(10L).tournament(TournamentStorageMapper.INSTANCE.snapshot(tournamentStartingIn(2))).player(PROFILES.toProfile(player))
                .status(RegistrationStatus.CANCELLED).isActive(false).partnerActionToken("PAT_X").build();
        when(pairs.byReserveLink("PAT_X")).thenReturn(Optional.of(reg));

        when(pairs.tournamentForReserveLink("PAT_X")).thenReturn(Optional.of(TOURNAMENT_ID));
        when(tournaments.lock(TOURNAMENT_ID)).thenReturn(Optional.of(reg.getTournament()));
        service.cancelReserveByToken("PAT_X"); // no debe lanzar

        verify(cancellations, never()).cancel(any(), any(), any());
        verify(emailService, never()).sendRegistrationCancelledEmail(
                any(), any(), any(), any(), any(), any(), any(), any());
    }
}
