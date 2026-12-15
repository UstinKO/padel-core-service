package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.playoff.TeamPlayoffWrites;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.persistence.identity.PlayerProfileMapperImpl;
import com.padle.core.persistence.tournament.TournamentStorageMapper;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.dto.PaymentManagementViewDto;
import com.padle.core.padelcoreservice.dto.PaymentUpdateDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.service.PaymentAttendanceWorkflow.Arrival;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentAttendanceWorkflowTest {
    private final PaymentService payments = mock(PaymentService.class);
    private final TeamPlayoffService conduct = mock(TeamPlayoffService.class);
    private final TournamentCardStore tournaments = mock(TournamentCardStore.class);
    private final PairRegistrations registrations = mock(PairRegistrations.class);
    private final TeamPlayoffWrites roster = mock(TeamPlayoffWrites.class);
    private final PaymentAttendanceWorkflow workflow = new PaymentAttendanceWorkflow(payments, conduct,
            tournaments, registrations, roster);
    private final Tournament event = Tournament.builder().id(10L).tipo(TournamentType.AMERICANO_TEAMS)
            .deadlineCancelacion(LocalDateTime.of(2026, 12, 1, 12, 0)).build();
    private final UUID booking = UUID.randomUUID();
    private final PlayerPadel first = PlayerPadel.builder().id(1L).nombre("Первый").build();
    private final PlayerPadel second = PlayerPadel.builder().id(2L).nombre("Второй").build();
    private final TournamentRegistration main = TournamentRegistration.builder().id(101L).tournament(event)
            .player(first).partner(second).isDoubleRegistration(true).status(RegistrationStatus.CONFIRMED)
            .pairBookingId(booking).build();

    @BeforeEach
    void setup() {
        when(tournaments.lock(10L)).thenAnswer(call -> Optional.of(TournamentStorageMapper.INSTANCE.snapshot(event)));
        when(registrations.lock(101L)).thenAnswer(call -> Optional.of(mainSnapshot()));
        doAnswer(call -> {
            main.setPartnerAttended(true);
            return null;
        }).when(registrations).setGuestAttendance(101L, true);
    }

    @Test
    void aNewPaymentReviewsBothAbsentPlayersOnceAndKeepsPaymentSeparate() {
        var before = List.of(row(101, false, false, null), row(102, false, false, null));
        var after = List.of(row(101, false, false, PaymentStatus.PAID), row(102, false, false, null));
        when(payments.getPaymentManagementData(10L)).thenReturn(before, after, after, after);
        assertThat(workflow.save(10L, List.of(paid(101, false)), 99L))
                .extracting(PaymentAttendanceWorkflow.Candidate::registrationId).containsExactly(101L, 102L);
        assertThat(workflow.save(10L, List.of(paid(101, false)), 99L)).isEmpty();
        assertThat(main.getAttended()).isFalse();
        verify(conduct, never()).addTeamFromRegistration(anyLong(), anyLong(), eq(false), eq(true));
    }

    @Test
    void aGuestsNewPaymentReviewsThePairWithoutMarkingAnyoneAutomatically() {
        main.setPartner(null);
        main.setPartnerFirstName("Гость");
        var before = List.of(row(101, false, false, null), row(101, true, false, null));
        var after = List.of(row(101, false, false, null), row(101, true, false, PaymentStatus.PAID));
        when(payments.getPaymentManagementData(10L)).thenReturn(before, after);
        assertThat(workflow.save(10L, List.of(paid(101, true)), 99L))
                .extracting(PaymentAttendanceWorkflow.Candidate::partnerRow).containsExactly(false, true);
        assertThat(main.getPartnerAttended()).isFalse();
    }

    @Test
    void bothArrivedAreIncludedWithoutPaymentOrAnExtraButton() {
        var here = List.of(row(101, false, true, null), row(102, false, true, null));
        when(payments.getPaymentManagementData(10L)).thenReturn(here);
        workflow.save(10L, List.of(), 99L);
        verify(conduct).addTeamFromRegistration(10L, 101L, false, true);
        verify(conduct).syncPaymentStatusForTournament(10L, Set.of(101L));
    }

    @Test
    void fixedPlayoffAndRoundRobinRostersAreNotExpandedByPaymentActions() {
        var here = List.of(row(101, false, true, null), row(102, false, true, null));
        when(payments.getPaymentManagementData(10L)).thenReturn(here);
        when(registrations.find(101L)).thenAnswer(call -> Optional.of(mainSnapshot()));
        when(conduct.isPlayoffStarted(10L)).thenReturn(true);
        workflow.save(10L, List.of(), 99L);
        assertThatThrownBy(() -> workflow.saveAndInclude(10L, List.of(), 99L, 101L))
                .isInstanceOf(InvalidStateException.class);
        when(conduct.isPlayoffStarted(10L)).thenReturn(false);
        when(roster.hasCircleRounds(10L)).thenReturn(true);
        workflow.save(10L, List.of(), 99L);
        assertThatThrownBy(() -> workflow.saveAndInclude(10L, List.of(), 99L, 101L))
                .isInstanceOf(InvalidStateException.class);
        verify(conduct, never()).addTeamFromRegistration(anyLong(), anyLong(), eq(false), eq(true));
        verify(conduct, never()).addTeamFromRegistration(anyLong(), anyLong(), eq(false), eq(false));
    }

    @Test
    void reserveAndNoShowDoNotBecomeReadyFromARecordedPayment() {
        var firstRow = row(101, false, false, null);
        var partnerRow = row(102, false, false, null);
        firstRow.setReserve(true);
        when(payments.getPaymentManagementData(10L)).thenReturn(List.of(firstRow, partnerRow));
        assertThat(workflow.save(10L, List.of(paid(101, false)), 99L)).isEmpty();
        firstRow.setReserve(false);
        when(roster.teams(10L)).thenReturn(List.of(AmericanoTeam.builder()
                .player1(first).player2(second).status(AmericanoPlayerStatus.NO_SHOW).build()));
        assertThat(workflow.save(10L, List.of(paid(101, false)), 99L)).isEmpty();
        assertThatThrownBy(() -> workflow.markArrived(10L, List.of(new Arrival(101, false, booking, true))))
                .isInstanceOf(InvalidStateException.class);
        assertThat(main.getAttended()).isFalse();
    }

    @Test
    void reviewMarksOnlySelectedGuestAndDoesNotWriteAnotherPayment() {
        main.setPartner(null);
        main.setPartnerFirstName("Гость");
        when(payments.getPaymentManagementData(10L)).thenReturn(List.of(
                row(101, false, false, PaymentStatus.PAID), row(101, true, true, null)));
        workflow.markArrived(10L, List.of(new Arrival(101, false, booking, false),
                new Arrival(101, true, booking, true)));
        assertThat(main.getAttended()).isFalse();
        assertThat(main.getPartnerAttended()).isTrue();
        var arrivedAt = main.getPartnerAttendedAt();
        workflow.markArrived(10L, List.of(new Arrival(101, true, booking, true)));
        assertThat(main.getPartnerAttendedAt()).isEqualTo(arrivedAt);
        verify(payments, never()).savePaymentManagementData(anyLong(), anyList(), anyLong());
    }

    @Test
    void changedBookingOrFinishedEventRejectsReviewBeforeAttendanceChanges() {
        assertThatThrownBy(() -> workflow.markArrived(10L,
                List.of(new Arrival(101, false, UUID.randomUUID(), true))))
                .isInstanceOf(InvalidStateException.class);
        event.setEstado(TournamentStatus.FINALIZADO);
        assertThatThrownBy(() -> workflow.markArrived(10L, List.of(new Arrival(101, false, booking, true))))
                .isInstanceOf(InvalidStateException.class);
        assertThat(main.getAttended()).isFalse();
        verify(conduct, never()).syncPaymentStatusForTournament(anyLong(), anySet());
    }

    @Test
    void partialArrivalHasAnExplicitPairState() {
        var firstRow = row(101, false, true, null);
        var partnerRow = row(102, false, false, null);
        workflow.describe(List.of(firstRow, partnerRow));
        assertThat(firstRow.getPairPresence()).isEqualTo("one");
    }

    @Test
    void anOldBrowserFormWithoutAPresenceSnapshotRequiresRefreshBeforeAnyWrite() {
        var old = paid(101, false);
        old.setOriginalAttended(null);
        assertThatThrownBy(() -> workflow.save(10L, List.of(old), 99L))
                .isInstanceOf(InvalidStateException.class).hasMessage("admin.payments.presence.stale");
        verify(payments, never()).savePaymentManagementData(anyLong(), anyList(), anyLong());
    }

    private PairRegistration mainSnapshot() {
        var profiles = new PlayerProfileMapperImpl();
        return PairRegistration.builder().id(main.getId()).tournament(TournamentStorageMapper.INSTANCE.snapshot(event))
                .player(profiles.toProfile(main.getPlayer())).partner(profiles.toProfile(main.getPartner()))
                .isActive(main.getIsActive()).isDoubleRegistration(main.getIsDoubleRegistration()).status(main.getStatus())
                .pairBookingId(main.getPairBookingId()).partnerFirstName(main.getPartnerFirstName()).build();
    }

    private PaymentManagementViewDto row(long id, boolean guest, boolean arrived, PaymentStatus status) {
        var row = new PaymentManagementViewDto();
        row.setRegistrationId(id);
        row.setPairBookingId(booking);
        row.setPlayerId(guest ? null : id - 100);
        row.setPairGroupId(1L);
        row.setPlayerName(guest ? "Гость" : "Игрок " + id);
        row.setPartnerRow(guest);
        row.setMainRow(id == 101 && !guest);
        row.setDoubleRegistration(!guest);
        row.setAttended(arrived);
        row.setPaymentStatus(status);
        return row;
    }

    private PaymentUpdateDto paid(long id, boolean guest) {
        var update = new PaymentUpdateDto();
        update.setRegistrationId(id);
        update.setPartnerRow(guest);
        update.setPaymentStatus(PaymentStatus.PAID);
        update.setOriginalAttended(false);
        update.setOriginalPairBookingId(booking);
        return update;
    }
}
