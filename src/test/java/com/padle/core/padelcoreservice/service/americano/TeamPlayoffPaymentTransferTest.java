package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.controller.view.PaymentManagementController;
import com.padle.core.padelcoreservice.controller.view.PaymentManagementController.PaymentRowForm;
import com.padle.core.padelcoreservice.controller.view.PaymentManagementController.PaymentUpdateForm;
import com.padle.core.padelcoreservice.dto.PaymentUpdateDto;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.PaymentService;
import com.padle.core.padelcoreservice.service.PaymentAttendanceWorkflow;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffTeamRequest;
import com.padle.core.padelcoreservice.service.SoloRosterTeams;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.persistence.conduct.americano.AmericanoMatchRepository;
import com.padle.core.persistence.conduct.americano.AmericanoRoundRepository;
import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.persistence.conduct.americano.AmericanoTeamRepository;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.Payment;
import com.padle.core.persistence.tournament.PaymentRepository;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

class TeamPlayoffPaymentTransferTest {
    private final TournamentRepository tournaments = mock(TournamentRepository.class);
    private final TournamentRegistrationRepository registrations = mock(TournamentRegistrationRepository.class);
    private final AmericanoTeamRepository teams = mock(AmericanoTeamRepository.class);
    private final AmericanoRoundRepository rounds = mock(AmericanoRoundRepository.class);
    private final AmericanoMatchRepository matches = mock(AmericanoMatchRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final List<AmericanoTeam> savedTeams = new ArrayList<>();
    private final List<TournamentRegistration> savedRows = new ArrayList<>();
    private final List<Payment> savedPayments = new ArrayList<>();
    private final Tournament event = Tournament.builder().id(10L).tipo(TournamentType.AMERICANO_TEAMS).build();
    private final LocalDateTime arrival = LocalDateTime.of(2026, 12, 1, 14, 0);
    private TeamPlayoffService conduct;

    @BeforeEach
    void setUp() {
        var roster = new SoloRosterTeams(teams, matches, rounds, registrations, payments, null);
        conduct = spy(new TeamPlayoffService(null, tournaments, teams, rounds, matches, null,
                null, registrations, mock(TournamentRegistrations.class), null, null, roster, null, null));
        when(tournaments.findById(10L)).thenReturn(Optional.of(event));
        when(tournaments.lockById(10L)).thenReturn(Optional.of(event));
        when(teams.findById(anyLong())).thenAnswer(call -> savedTeams.stream()
                .filter(team -> team.getId().equals(call.getArgument(0))).findFirst());
        when(registrations.findByTournamentIdOrderByPositionAscWaitlistPositionAsc(10L)).thenReturn(savedRows);
        when(registrations.findByTournamentId(10L)).thenReturn(savedRows);
        when(registrations.lockById(anyLong())).thenAnswer(call -> savedRows.stream()
                .filter(row -> row.getId().equals(call.getArgument(0))).findFirst());
        when(registrations.findById(anyLong())).thenAnswer(call -> savedRows.stream()
                .filter(row -> row.getId().equals(call.getArgument(0))).findFirst());
        when(payments.findByTournamentId(10L)).thenReturn(savedPayments);
        when(teams.findByTournamentId(10L)).thenReturn(savedTeams);
        when(teams.existsByTournamentIdAndPlayer1Id(eq(10L), anyLong())).thenAnswer(call -> savedTeams.stream()
                .anyMatch(team -> team.getPlayer1().getId().equals(call.getArgument(1))));
        when(teams.existsByTournamentIdAndPlayer2Id(eq(10L), anyLong())).thenAnswer(call -> savedTeams.stream()
                .anyMatch(team -> team.getPlayer2() != null && team.getPlayer2().getId().equals(call.getArgument(1))));
        when(teams.save(any(AmericanoTeam.class))).thenAnswer(call -> {
            AmericanoTeam team = call.getArgument(0);
            if (team.getId() == null) {
                team.setId(1000L + savedTeams.size());
                savedTeams.add(team);
            }
            return team;
        });
    }

    @ParameterizedTest
    @CsvSource({"false,true,true,true", "true,true,true,true", "false,true,false,true",
            "true,false,true,true", "true,true,false,true", "false,false,true,true",
            "false,true,true,false", "true,true,true,false"})
    void importTransfersSavedIndividualPresenceAndMoney(boolean guest, boolean firstHere,
                                                        boolean secondHere, boolean paid) {
        var main = pair(1L, guest, firstHere, secondHere, paid);
        assertThat(conduct.importFromRegistrations(10L)).isEqualTo(1);
        var imported = savedTeams.get(0);
        assertThat(imported.getAttended()).isEqualTo(firstHere && secondHere);
        assertThat(imported.getHasPaid()).isEqualTo(paid);
        assertThat(imported.getReadyAt()).isEqualTo(firstHere && secondHere ? arrival.plusMinutes(2) : null);
        assertThat(imported.getPlayer1()).isSameAs(main.getPlayer());
        imported.setAttended(false);
        assertThat(conduct.importFromRegistrations(10L)).isZero();
        assertThat(savedTeams).hasSize(1);
        assertThat(imported.getAttended()).isFalse();
    }

    @Test
    void importingAnotherPairPreservesManualPresenceAndPaymentOfExistingTeam() {
        var existing = manualTeam(pair(1L, false, false, false, false), true);
        pair(3L, true, true, true, false);
        assertThat(conduct.importFromRegistrations(10L)).isEqualTo(1);
        assertThat(existing.getAttended()).isTrue();
        assertThat(existing.getHasPaid()).isTrue();
        assertThat(existing.getReadyAt()).isEqualTo(arrival.minusMinutes(5));
        assertThat(savedTeams.get(1).getAttended()).isTrue();
        assertThat(savedTeams.get(1).getHasPaid()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void savingBothArrivalsWorksBeforeOrAfterImportWithoutToggling(boolean importFirst) {
        pair(1L, false, false, false, false);
        if (importFirst) conduct.importFromRegistrations(10L);
        var service = new PaymentService(payments, registrations, null, conduct, tournaments);
        var updates = savedRows.stream().map(row -> {
            var update = new PaymentUpdateDto();
            update.setRegistrationId(row.getId());
            update.setAttended(true);
            return update;
        }).toList();
        service.savePaymentManagementData(10L, updates, 99L);
        if (!importFirst) conduct.importFromRegistrations(10L);
        assertThat(savedTeams.get(0).getAttended()).isTrue();
        assertThat(savedTeams.get(0).getHasPaid()).isFalse();
        var ready = savedTeams.get(0).getReadyAt();
        service.savePaymentManagementData(10L, updates, 99L);
        assertThat(savedTeams.get(0).getAttended()).isTrue();
        assertThat(savedTeams.get(0).getReadyAt()).isEqualTo(ready);
    }

    @ParameterizedTest
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void includingOnePairDoesNotClearAnotherTeamsManualPresence(boolean guest, boolean secondHere) {
        var existing = manualTeam(pair(1L, false, false, false, false), true);
        var main = pair(3L, guest, true, secondHere, false);
        var paymentService = mock(PaymentService.class);
        doAnswer(call -> {
            conduct.syncPaymentStatusForTournament(10L, Set.of());
            return null;
        }).when(paymentService).savePaymentManagementData(eq(10L), anyList(), anyLong());
        var controller = new PaymentManagementController(null, paymentService, conduct,
                mock(TournamentAccessService.class), null, null,
                new PaymentAttendanceWorkflow(paymentService, conduct, tournaments, registrations, teams, rounds));
        var row = new PaymentRowForm();
        row.setRegistrationId(main.getId());
        row.setAttended(true);
        row.setOriginalAttended(true);
        row.setOriginalPairBookingId(main.getPairBookingId());
        var form = new PaymentUpdateForm();
        form.setPayments(List.of(row));
        var flash = new RedirectAttributesModelMap();
        controller.saveAndAddTeam(10L, form, main.getId(), Owner.builder().id(99L).build(), flash);
        assertThat(flash.getFlashAttributes()).doesNotContainKey("errorMessage");
        assertThat(savedTeams).hasSize(2);
        assertThat(savedTeams.get(1).getAttended()).isEqualTo(secondHere);
        assertThat(savedTeams.get(1).getHasPaid()).isFalse();
        assertThat(existing.getAttended()).isTrue();
        assertThat(existing.getReadyAt()).isEqualTo(arrival.minusMinutes(5));
    }

    @Test
    void reserveAndIncompletePairAreNotImported() {
        pair(1L, false, true, true, true).setStatus(RegistrationStatus.WAITLIST);
        savedRows.get(1).setStatus(RegistrationStatus.WAITLIST);
        var incomplete = pair(3L, true, true, true, true);
        incomplete.setPartnerFirstName(null);
        assertThat(conduct.importFromRegistrations(10L)).isZero();
        assertThat(savedTeams).isEmpty();
    }

    @Test
    void unchangedCheckedRowsRepairAnOldImportWithoutChangingArrivalTime() {
        pair(1L, false, true, true, false);
        conduct.importFromRegistrations(10L);
        var team = savedTeams.get(0);
        var ready = team.getReadyAt();
        team.setAttended(false);
        var updates = savedRows.stream().map(row -> {
            var update = new PaymentUpdateDto();
            update.setRegistrationId(row.getId());
            update.setOriginalAttended(true);
            update.setOriginalPairBookingId(row.getPairBookingId());
            update.setAttended(true);
            return update;
        }).toList();
        new PaymentService(payments, registrations, null, conduct, tournaments)
                .savePaymentManagementData(10L, updates, 99L);
        assertThat(team.getAttended()).isTrue();
        assertThat(team.getReadyAt()).isEqualTo(ready);
    }

    @Test
    void manualConductArrivalUpdatesBothRegistrationsAndSurvivesAnOldForm() {
        var team = manualTeam(pair(1L, false, false, false, false), false);
        team.setReadyAt(null);
        var request = new TeamPlayoffTeamRequest();
        request.setAttended(true);
        conduct.updateTeam(team.getId(), request);
        assertThat(savedRows).allSatisfy(row -> assertThat(row.getAttended()).isTrue());
        var ready = team.getReadyAt();
        var oldForm = savedRows.stream().map(row -> {
            var update = new PaymentUpdateDto();
            update.setRegistrationId(row.getId());
            update.setOriginalAttended(false);
            update.setOriginalPairBookingId(row.getPairBookingId());
            update.setAttended(false);
            return update;
        }).toList();
        new PaymentService(payments, registrations, null, conduct, tournaments)
                .savePaymentManagementData(10L, oldForm, 99L);
        assertThat(savedRows).allSatisfy(row -> assertThat(row.getAttended()).isTrue());
        assertThat(team.getAttended()).isTrue();
        assertThat(team.getReadyAt()).isEqualTo(ready);
    }

    @Test
    void anOldCheckedFormDoesNotUndoManualRemovalOfPresence() {
        pair(1L, false, true, true, false);
        conduct.importFromRegistrations(10L);
        var team = savedTeams.get(0);
        var request = new TeamPlayoffTeamRequest();
        request.setAttended(false);
        conduct.updateTeam(team.getId(), request);
        var oldForm = savedRows.stream().map(row -> {
            var update = new PaymentUpdateDto();
            update.setRegistrationId(row.getId());
            update.setOriginalAttended(true);
            update.setOriginalPairBookingId(row.getPairBookingId());
            update.setAttended(true);
            return update;
        }).toList();
        new PaymentService(payments, registrations, null, conduct, tournaments)
                .savePaymentManagementData(10L, oldForm, 99L);
        assertThat(savedRows).allSatisfy(row -> assertThat(row.getAttended()).isFalse());
        assertThat(team.getAttended()).isFalse();
    }

    private TournamentRegistration pair(long firstId, boolean guest, boolean firstHere,
                                        boolean secondHere, boolean paid) {
        var first = PlayerPadel.builder().id(firstId).nombre("Игрок " + firstId).build();
        var second = PlayerPadel.builder().id(firstId + 1).nombre("Игрок " + (firstId + 1)).build();
        var booking = UUID.randomUUID();
        var main = TournamentRegistration.builder().id(firstId + 100).tournament(event).player(first)
                .partner(guest ? null : second).partnerFirstName(guest ? "Гость" : null)
                .mainPlayerId(firstId).pairBookingId(booking).position((int) firstId)
                .isActive(true).isDoubleRegistration(true).status(RegistrationStatus.CONFIRMED)
                .attended(firstHere).partnerAttended(guest && secondHere).build();
        main.setAttendedAt(firstHere ? arrival : null);
        main.setPartnerAttendedAt(guest && secondHere ? arrival.plusMinutes(2) : null);
        savedRows.add(main);
        if (paid) savedPayments.add(payment(main, false));
        if (guest) {
            if (paid) savedPayments.add(payment(main, true));
        } else {
            var partner = TournamentRegistration.builder().id(firstId + 101).tournament(event).player(second)
                    .partner(first).mainPlayerId(firstId).pairBookingId(booking).position((int) firstId)
                    .isActive(true).isDoubleRegistration(true).status(RegistrationStatus.CONFIRMED)
                    .attended(secondHere).build();
            partner.setAttendedAt(secondHere ? arrival.plusMinutes(2) : null);
            savedRows.add(partner);
            if (paid) savedPayments.add(payment(partner, false));
        }
        return main;
    }

    private Payment payment(TournamentRegistration row, boolean guest) {
        return Payment.builder().registration(row).pairBookingId(row.getPairBookingId())
                .status(PaymentStatus.PAID).isActive(true).notes(guest ? "PARTNER_PAYMENT" : null).build();
    }

    private AmericanoTeam manualTeam(TournamentRegistration main, boolean attended) {
        var team = AmericanoTeam.builder().id(500L).tournament(event).player1(main.getPlayer())
                .player2(main.getPartner()).teamNumber(1).status(AmericanoPlayerStatus.ACTIVE)
                .attended(attended).hasPaid(true).readyAt(arrival.minusMinutes(5)).build();
        savedTeams.add(team);
        return team;
    }
}
