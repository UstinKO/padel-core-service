package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.IndividualRegistrationCommand;
import com.padle.core.application.registration.CanchaBookingLifecycle;

import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentEditing;
import com.padle.core.persistence.identity.PlayerProfileMapperImpl;
import com.padle.core.persistence.tournament.JpaTournamentRegistrations;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistrationCommand;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.persistence.tournament.RegistrationSnapshotMapperImpl;
import com.padle.core.persistence.tournament.TournamentStorageMapper;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import org.junit.jupiter.api.Test;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
import com.padle.core.application.registration.RegistrationCancellationHistory;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.mock;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Письма при изменении статуса регистрации (LFPT-0752): отмена, перевод в резерв
 * администратором, перевод из резерва в основной состав администратором.
 */
@ExtendWith(MockitoExtension.class)
class TournamentServiceStatusChangeNotificationTest {

    @Mock private TournamentRepository tournamentRepository;
    @Mock private TournamentRegistrationRepository registrationRepository;
    @Mock private InternalClubReadPort clubReads;
    @Mock private EmailService emailService;
    @Mock private PairTermsService pairTerms;
    @Mock private PairRegistrations pairs;

    private TournamentService service;

    private PlayerPadel player;
    private Tournament tournament;

    private void initService() {
        var cards = mock(TournamentCardStore.class);
        lenient().when(cards.lock(1L)).thenAnswer(call -> Optional.of(TournamentStorageMapper.INSTANCE.snapshot(tournament)));
        var registrationSnapshots = new RegistrationSnapshotMapperImpl(new PlayerProfileMapperImpl());
        var registrations = new JpaTournamentRegistrations(tournamentRepository, registrationRepository,
                null, registrationSnapshots, null);
        var cancellations = new RegistrationCancellationService(mock(CanchaBookingLifecycle.class), mock(RegistrationCancellationHistory.class),
                registrations, null, null, null, null);
        var individual = new IndividualRegistrationService(cards, registrations, new IndividualRegistrationCommand(registrations),
                null, clubReads, null,
                cancellations, emailService, null, mock(CanchaRegistrationPrices.class));
        var commands = new PairRegistrationCommand(cards, registrations, pairs, null);
        var wiring = new PairRosterConfiguration();
        var roster = wiring.pairRosterChanges(cancellations, pairs, pairTerms, registrations, cards, null, commands,
                wiring.pairRosterMail(emailService, clubReads, "http://localhost:8080"),
                mock(ParticipationRequests.class), individual, null);
        service = new TournamentService(cancellations, null, null, clubReads, mock(TournamentAccessService.class),
                null, null, null, null, cards, registrations, individual, commands, roster, new TournamentEditing(cards, roster));
    }

    private void commonStubs() {
        initService();
        lenient().when(clubReads.findById(anyLong())).thenReturn(Optional.empty());
        lenient().when(registrationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(registrationRepository.saveAll(any())).thenReturn(List.of());
        lenient().when(registrationRepository.findByTournamentIdAndStatusOrderByPositionAsc(anyLong(), any()))
                .thenReturn(List.of());
        lenient().when(registrationRepository.findByTournamentIdAndStatusOrderByWaitlistPositionAsc(anyLong(), any()))
                .thenReturn(List.of());
        lenient().when(registrationRepository.findMaxWaitlistPosition(anyLong())).thenReturn(Optional.of(0));
    }

    private Tournament aTournament() {
        LocalDateTime start = LocalDateTime.now().plusDays(2);
        return Tournament.builder()
                .id(1L).nombre("Torneo de prueba")
                .modalidad(Modalidad.INDIVIDUAL).tipo(TournamentType.AMERICANO)
                .estado(TournamentStatus.REGISTRO_ABIERTO)
                .cupoMax(16).clubId(5L)
                .fechaInicio(start.toLocalDate()).horaInicio(start.toLocalTime())
                .isActive(true).build();
    }

    private PlayerPadel aPlayer() {
        return PlayerPadel.builder().id(2L).email("jugador@example.com").nombre("Jugador").build();
    }

    @Test
    void cancelRegistration_autocancelacionDelJugador_enviaEmailDeCancelacionConMotivo() {
        commonStubs();
        tournament = aTournament();
        player = aPlayer();
        // Estado inicial WAITLIST (no CONFIRMED) para no disparar processWaitlistForTournament —
        // el envío del email es incondicional, no depende del estado anterior.
        TournamentRegistration reg = TournamentRegistration.builder()
                .id(12L).tournament(tournament).player(player)
                .status(RegistrationStatus.WAITLIST).isActive(true).build();

        when(registrationRepository.findByTournamentIdAndPlayerId(1L, 2L)).thenReturn(Optional.of(reg));
        when(registrationRepository.getReferenceById(reg.getId())).thenReturn(reg);
        lenient().when(tournamentRepository.getReferenceById(1L)).thenReturn(tournament);
        lenient().when(tournamentRepository.lockById(1L)).thenReturn(Optional.of(tournament));

        service.cancelRegistration(1L, 2L, "No puedo asistir");

        assertThat(reg.getStatus()).isEqualTo(RegistrationStatus.CANCELLED);
        assertThat(reg.getIsActive()).isFalse();
        verify(emailService).sendRegistrationCancelledEmail(
                eq(player.getEmail()), eq(player.getNombre()), eq(tournament.getNombre()),
                any(), any(), any(), eq("No puedo asistir"), eq(player.getLocale()));
    }

    @Test
    void moveToWaitlist_confirmado_enviaEmailDeMovidoAReserva_noDeListaDeEsperaGenerico() {
        commonStubs();
        tournament = aTournament();
        player = aPlayer();
        TournamentRegistration reg = TournamentRegistration.builder()
                .id(10L).tournament(tournament).player(player)
                .status(RegistrationStatus.CONFIRMED).position(1).isActive(true).build();

        when(registrationRepository.findByTournamentIdAndPlayerId(1L, 2L)).thenReturn(Optional.of(reg));
        when(registrationRepository.getReferenceById(reg.getId())).thenReturn(reg);
        lenient().when(tournamentRepository.lockById(1L)).thenReturn(Optional.of(tournament));
        when(registrationRepository.countByTournamentIdAndStatus(1L, RegistrationStatus.CONFIRMED)).thenReturn(5L);

        service.moveToWaitlist(1L, 2L, new Owner());

        assertThat(reg.getStatus()).isEqualTo(RegistrationStatus.WAITLIST);
        verify(emailService).sendMovedToReserveEmail(
                eq(player.getEmail()), eq(player.getNombre()), eq(tournament.getNombre()),
                any(), any(), any(), eq(player.getLocale()));
        verify(emailService, never())
                .sendWaitlistNotificationEmail(any(), any(), any(), any(), any(), any(), anyInt(), any());
    }

    @Test
    void moveToMain_enReserva_enviaEmailDeConfirmacion() {
        commonStubs();
        tournament = aTournament();
        tournament.setCupoMax(5);
        player = aPlayer();
        TournamentRegistration reg = TournamentRegistration.builder()
                .id(11L).tournament(tournament).player(player)
                .status(RegistrationStatus.WAITLIST).waitlistPosition(1).isActive(true).build();

        when(registrationRepository.findByTournamentIdAndPlayerId(1L, 2L)).thenReturn(Optional.of(reg));
        when(registrationRepository.getReferenceById(reg.getId())).thenReturn(reg);
        when(tournamentRepository.getReferenceById(1L)).thenReturn(tournament);
        lenient().when(tournamentRepository.lockById(1L)).thenReturn(Optional.of(tournament));
        when(registrationRepository.countByTournamentIdAndStatus(1L, RegistrationStatus.CONFIRMED)).thenReturn(5L);

        service.moveToMain(1L, 2L, new Owner());

        assertThat(reg.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(reg.getPosition()).isEqualTo(6);
        assertThat(reg.getWaitlistPosition()).isNull();
        assertThat(tournament.getCupoMax()).isEqualTo(6);
        verify(emailService).sendWaitlistAutoConfirmEmail(
                eq(player.getEmail()), eq(player.getNombre()), eq(tournament.getNombre()),
                any(), any(), any(), any(), eq(player.getLocale()));
    }

    @Test
    void cancelPairRegistration_parejaCompleta_enviaEmailDeCancelacionAAmbosJugadores() {
        commonStubs();
        tournament = aTournament();
        tournament.setModalidad(Modalidad.DOBLES);
        PlayerPadel mainPlayer = aPlayer();
        PlayerPadel partner = PlayerPadel.builder().id(3L).email("partner@example.com").nombre("Compañero").build();

        TournamentRegistration mainReg = TournamentRegistration.builder()
                .id(20L).tournament(tournament).player(mainPlayer).partner(partner)
                .status(RegistrationStatus.CONFIRMED).position(1).isActive(true).isDoubleRegistration(true).build();
        TournamentRegistration partnerReg = TournamentRegistration.builder()
                .id(21L).tournament(tournament).player(partner).partner(mainPlayer)
                .mainPlayerId(mainPlayer.getId())
                .status(RegistrationStatus.CONFIRMED).position(1).isActive(true).isDoubleRegistration(true).build();

        var profiles = new PlayerProfileMapperImpl();
        var event = TournamentStorageMapper.INSTANCE.snapshot(tournament);
        var mainPair = PairRegistration.builder().id(mainReg.getId()).tournament(event)
                .player(profiles.toProfile(mainPlayer)).partner(profiles.toProfile(partner))
                .isActive(true).isDoubleRegistration(true).status(RegistrationStatus.CONFIRMED).build();
        var partnerPair = PairRegistration.builder().id(partnerReg.getId()).tournament(event)
                .player(profiles.toProfile(partner)).partner(profiles.toProfile(mainPlayer))
                .isActive(true).isDoubleRegistration(true).status(RegistrationStatus.CONFIRMED).build();
        when(pairs.forPlayer(1L, mainPlayer.getId())).thenReturn(Optional.of(mainPair));
        when(pairs.find(mainReg.getId())).thenReturn(Optional.of(mainPair));
        when(pairs.find(partnerReg.getId())).thenReturn(Optional.of(partnerPair));
        when(pairTerms.memberIds(mainReg.getId())).thenReturn(List.of(mainReg.getId(), partnerReg.getId()));
        when(registrationRepository.getReferenceById(mainReg.getId())).thenReturn(mainReg);
        when(registrationRepository.getReferenceById(partnerReg.getId())).thenReturn(partnerReg);
        lenient().when(tournamentRepository.getReferenceById(1L)).thenReturn(tournament);
        lenient().when(tournamentRepository.lockById(1L)).thenReturn(Optional.of(tournament));
        // confirmedCount >= cupoMax de la prueba para no disparar processWaitlistForTournament
        lenient().when(registrationRepository.countByTournamentIdAndStatus(1L, RegistrationStatus.CONFIRMED)).thenReturn(16L);

        service.cancelPairRegistration(1L, mainPlayer.getId(), "No pueden asistir");

        verify(emailService).sendRegistrationCancelledEmail(
                eq(mainPlayer.getEmail()), eq(mainPlayer.getNombre()), eq(tournament.getNombre()),
                any(), any(), any(), eq("No pueden asistir"), eq(mainPlayer.getLocale()));
        verify(emailService).sendRegistrationCancelledEmail(
                eq(partner.getEmail()), eq(partner.getNombre()), eq(tournament.getNombre()),
                any(), any(), any(), eq("No pueden asistir"), eq(partner.getLocale()));
    }
}
