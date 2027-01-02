package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.RegistrationCancellationHistory;
import com.padle.core.application.registration.TournamentParticipation;
import com.padle.core.application.registration.ParticipationReviews;

import com.padle.core.application.registration.PlayerEventRegistrations;
import com.padle.core.application.registration.PlayerEventRegistrations.Event;
import com.padle.core.application.registration.PlayerEventRegistrations.ReviewRegistration;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.model.*;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.persistence.identity.PlayerProfileMapperImpl;
import com.padle.core.persistence.tournament.RegistrationSnapshotMapperImpl;
import com.padle.core.persistence.tournament.TournamentStorageMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.time.*;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TournamentParticipationTelegramTest {
    private final ParticipationRequestStore requests = mock(ParticipationRequestStore.class);
    private final TournamentRegistrations registrations = mock(TournamentRegistrations.class);
    private final TournamentCardStore tournaments = mock(TournamentCardStore.class);
    private final PlayerEventRegistrations eventRegistrations = mock(PlayerEventRegistrations.class);
    private final PairTermsService terms = mock(PairTermsService.class, CALLS_REAL_METHODS);
    private final TournamentParticipationService service = new TournamentParticipationService(
            new TournamentParticipation(requests, tournaments, registrations, mock(TournamentService.class)::declineParticipation,
                    terms, new ParticipationReviews(requests, eventRegistrations), mock(RegistrationCancellationHistory.class)), mock(TournamentAccessService.class));
    private final PlayerPadel player = PlayerPadel.builder().id(42L).email("fixture@gmail.com").build();
    private Tournament tournament;
    private TournamentRegistration registration;
    private Request request;
    @BeforeEach void setup() {
        tournament = Tournament.builder().id(10L).fechaInicio(LocalDate.now().plusDays(1))
                .horaInicio(LocalTime.NOON).timeZone("America/Argentina/Buenos_Aires")
                .estado(TournamentStatus.REGISTRO_ABIERTO).modalidad(Modalidad.INDIVIDUAL)
                .tipo(TournamentType.CANCHA_ABIERTA).build();
        registration = TournamentRegistration.builder().id(20L).tournament(tournament).player(player)
                .status(RegistrationStatus.CONFIRMED).build();
        var snapshots = new RegistrationSnapshotMapperImpl(new PlayerProfileMapperImpl());
        when(registrations.find(20L)).thenAnswer(call -> Optional.of(snapshots.toView(registration)));
        when(tournaments.lock(10L)).thenAnswer(call -> Optional.of(TournamentStorageMapper.INSTANCE.snapshot(tournament)));
        issue(OffsetDateTime.now());
        doAnswer(call -> {
            request = new Request(request.id(), request.registrationId(), request.registrationVersion(), null,
                    request.trigger(), call.getArgument(1), request.expiresAt(), null);
            return null;
        }).when(requests).respond(any(), any(), anyLong(), any());
        lenient().when(eventRegistrations.findForReview(20L)).thenAnswer(invocation -> Optional.of(
                new ReviewRegistration(registration.getId(), new Event(tournament.getId(), tournament.getClubId(),
                        tournament.getNombre(), tournament.getTipo(), tournament.getEstado(), tournament.getModalidad(),
                        tournament.getGeneroFormato(), tournament.getCategoriaNivel(), tournament.getFechaInicio(),
                        tournament.getHoraInicio(), tournament.getTimeZone(), tournament.getIsActive(),
                        tournament.getEffectiveDeadlineCancelacion()), registration.getCancellationVersion(),
                        registration.getStatus(), registration.getIsActive(), registration.hasAcceptedPairTerms(),
                        player.getId(), player.getNombreCompleto(), player.isGuestAccount(), tournament.getTestTournament())));

    }

    private void issue(OffsetDateTime now) {
        request = new Request(java.util.UUID.randomUUID(), registration.getId(), registration.getCancellationVersion(),
                null, Trigger.ORGANIZER, ParticipationStatus.PENDING, now.plusDays(7), null);
        when(requests.findTournamentId(request.id())).thenReturn(Optional.of(10L));
        when(requests.findById(request.id())).thenAnswer(call -> Optional.of(request));
    }

    @Test void confirmsOnceWithoutChangingRosterAttendanceOrPayments() {
        long start = TournamentParticipationService.startsAt(tournament.getFechaInicio(), tournament.getHoraInicio(), tournament.getTimeZone()).getEpochSecond();
        assertThat(service.confirmTelegram(request.id(), player.getId(), start).status()).isEqualTo(ParticipationStatus.CONFIRMED);
        assertThat(service.confirmTelegram(request.id(), player.getId(), start).status()).isEqualTo(ParticipationStatus.CONFIRMED);
        verify(requests, times(1)).respond(eq(request.id()), eq(ParticipationStatus.CONFIRMED), eq(player.getId()), any());
        verify(registrations, times(1)).confirmParticipation(registration.getId());
        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
        assertThat(registration.getAttended()).isFalse();
        assertThat(registration.getPayments()).isEmpty();
    }
    @Test void verifiedTelegramCanAnswerAfterTheEmailLinkExpired() {
        issue(OffsetDateTime.now().minusDays(8));
        long start = TournamentParticipationService.startsAt(tournament.getFechaInicio(), tournament.getHoraInicio(), tournament.getTimeZone()).getEpochSecond();
        assertThat(service.confirmTelegram(request.id(), player.getId(), start).status())
                .isEqualTo(ParticipationStatus.CONFIRMED);
    }

    @Test void movedEventCannotBeConfirmedFromAnOldButton() {
        long obsoleteStart = TournamentParticipationService.startsAt(tournament.getFechaInicio(), tournament.getHoraInicio(), tournament.getTimeZone()).minusSeconds(3600).getEpochSecond();
        assertThatThrownBy(() -> service.confirmTelegram(request.id(), player.getId(), obsoleteStart)).isInstanceOf(AccountException.class);
        assertThat(request.status()).isEqualTo(ParticipationStatus.PENDING);
    }
    @Test void anotherPlayerCannotUseTheButton() {
        var stranger = PlayerPadel.builder().id(99L).email("stranger@gmail.com").build();
        long start = TournamentParticipationService.startsAt(tournament.getFechaInicio(), tournament.getHoraInicio(), tournament.getTimeZone()).getEpochSecond();
        assertThatThrownBy(() -> service.confirmTelegram(request.id(), stranger.getId(), start)).isInstanceOf(AccountException.class);
        assertThat(request.status()).isEqualTo(ParticipationStatus.PENDING);
    }
    @Test void cancelledAndRegisteredAgainIsADifferentCycle() {
        registration.setCancellationVersion(1L);
        long start = TournamentParticipationService.startsAt(tournament.getFechaInicio(), tournament.getHoraInicio(), tournament.getTimeZone()).getEpochSecond();
        assertThat(service.confirmTelegram(request.id(), player.getId(), start).outdated()).isTrue();
        assertThat(request.status()).isEqualTo(ParticipationStatus.PENDING);
    }

    @ParameterizedTest
    @EnumSource(value = TournamentType.class, names = {"CANCHA_ABIERTA", "PADEL_CLINIC", "AMERICANO", "KING_OF_COURT"})
    void individualFormatsCanConfirmWithoutEnablingPairCancellation(TournamentType type) {
        tournament.setTipo(type);
        assertThat(terms.isCancellable(TournamentStorageMapper.INSTANCE.snapshot(tournament))).isFalse();
        long start = TournamentParticipationService.startsAt(tournament.getFechaInicio(), tournament.getHoraInicio(), tournament.getTimeZone()).getEpochSecond();

        var answer = service.confirmTelegram(request.id(), player.getId(), start);

        assertThat(answer.status()).isEqualTo(ParticipationStatus.CONFIRMED);
        assertThat(answer.canDecline()).isFalse();
        verify(registrations).confirmParticipation(registration.getId());
        assertThat(registration.getAttended()).isFalse();
        assertThat(registration.getPayments()).isEmpty();
    }

    @Test void individualRequestCannotUsePairDeclineRules() {
        assertThat(service.review(request.id(), player.getId(), false).canDecline()).isFalse();
        assertThatThrownBy(() -> service.answer(request.id(), player.getId(),
                com.padle.core.padelcoreservice.dto.ParticipationDtos.Decision.DECLINE, false))
                .isInstanceOf(AccountException.class);
        assertThat(request.status()).isEqualTo(ParticipationStatus.PENDING);
        assertThat(registration.getStatus()).isEqualTo(RegistrationStatus.CONFIRMED);
    }

    @Test void pairCanStillConfirmAndUseItsExistingDeclineRules() {
        tournament.setModalidad(Modalidad.DOBLES);
        tournament.setTipo(TournamentType.AMERICANO_TEAMS);
        tournament.setDeadlineCancelacion(tournament.getFechaHoraInicioCompleta().minusHours(1));
        assertThat(terms.isCancellable(TournamentStorageMapper.INSTANCE.snapshot(tournament))).isTrue();
        long start = TournamentParticipationService.startsAt(tournament.getFechaInicio(), tournament.getHoraInicio(), tournament.getTimeZone()).getEpochSecond();

        var answer = service.confirmTelegram(request.id(), player.getId(), start);

        assertThat(answer.status()).isEqualTo(ParticipationStatus.CONFIRMED);
        assertThat(answer.canDecline()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = TournamentStatus.class, names = {"BORRADOR", "CANCELADO", "FINALIZADO"})
    void unavailableIndividualEventCannotBeConfirmed(TournamentStatus status) {
        tournament.setEstado(status);
        long start = TournamentParticipationService.startsAt(tournament.getFechaInicio(), tournament.getHoraInicio(), tournament.getTimeZone()).getEpochSecond();
        assertThatThrownBy(() -> service.confirmTelegram(request.id(), player.getId(), start))
                .isInstanceOf(AccountException.class);
        assertThat(request.status()).isEqualTo(ParticipationStatus.PENDING);
    }

    @Test void startedIndividualEventUsesItsOwnTimeZone() {
        var started = ZonedDateTime.now(ZoneId.of(tournament.getTimeZone())).minusMinutes(5);
        tournament.setFechaInicio(started.toLocalDate());
        tournament.setHoraInicio(started.toLocalTime());
        long start = TournamentParticipationService.startsAt(tournament.getFechaInicio(), tournament.getHoraInicio(), tournament.getTimeZone()).getEpochSecond();
        assertThatThrownBy(() -> service.confirmTelegram(request.id(), player.getId(), start))
                .isInstanceOf(AccountException.class);
        assertThat(request.status()).isEqualTo(ParticipationStatus.PENDING);
    }
}
