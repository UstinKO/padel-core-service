package com.padle.core.padelcoreservice.service;

import com.padle.core.web.admin.AdminPaymentAttendance;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.playoff.TeamPlayoffWrites;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.dto.PaymentManagementViewDto;
import com.padle.core.padelcoreservice.dto.PaymentUpdateDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.Serializable;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentAttendanceWorkflow implements AdminPaymentAttendance {
    private static final Set<RegistrationStatus> MAIN = Set.of(RegistrationStatus.CONFIRMED,
            RegistrationStatus.PARTNER_INVITED, RegistrationStatus.PAIR_REGISTERED);

    private final PaymentService payments;
    private final TeamPlayoffService conduct;
    private final TournamentCardStore tournaments;
    private final PairRegistrations registrations;
    private final TeamPlayoffWrites roster;

    public record Candidate(long registrationId, boolean partnerRow, UUID bookingId,
                            String playerName) implements Serializable, AdminPaymentAttendance.Candidate { }



    private record Row(long registrationId, boolean partnerRow) {
        static Row of(PaymentManagementViewDto row) {
            return new Row(row.getRegistrationId(), row.isPartnerRow());
        }
    }

    @Transactional
    public List<Candidate> save(long tournamentId, List<PaymentUpdateDto> updates, long ownerId) {
        var event = lock(tournamentId);
        if (event.fields().tipo() == TournamentType.AMERICANO_TEAMS
                && updates.stream().anyMatch(update -> update.getOriginalAttended() == null)) {
            throw new InvalidStateException("admin.payments.presence.stale");
        }
        var before = payments.getPaymentManagementData(tournamentId);
        var byRow = before.stream().collect(Collectors.toMap(Row::of, row -> row));
        var newGroups = updates.stream().filter(update -> update.getPaymentStatus() == PaymentStatus.PAID)
                .map(update -> byRow.get(new Row(update.getRegistrationId(), update.isPartnerRow())))
                .filter(Objects::nonNull).filter(row -> row.getPaymentStatus() != PaymentStatus.PAID)
                .map(PaymentManagementViewDto::getPairGroupId).collect(Collectors.toSet());
        payments.savePaymentManagementData(tournamentId, updates, ownerId);
        if (!open(event)) return List.of();
        var current = payments.getPaymentManagementData(tournamentId);
        includePresent(tournamentId, current);
        var blocked = blockedPlayers(tournamentId);
        var eligible = groups(current).entrySet().stream()
                .filter(entry -> newGroups.contains(entry.getKey()))
                .filter(entry -> complete(entry.getValue()))
                .filter(entry -> entry.getValue().stream().noneMatch(row -> blocked.contains(row.getPlayerId())))
                .flatMap(entry -> entry.getValue().stream()).filter(row -> !Boolean.TRUE.equals(row.getAttended()));
        return eligible.map(row -> new Candidate(row.getRegistrationId(), row.isPartnerRow(),
                row.getPairBookingId(), row.getPlayerName())).toList();
    }

    @Transactional
    public List<Candidate> saveAndInclude(long tournamentId, List<PaymentUpdateDto> updates,
                                          long ownerId, long registrationId) {
        var event = lock(tournamentId);
        if (!open(event)) throw new InvalidStateException("admin.payments.presence.stale");
        var row = registrations.find(registrationId)
                .filter(value -> value.getTournament().id().equals(tournamentId))
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));
        var review = save(tournamentId, updates, ownerId);
        if (!conduct.isRegisteredAsTeam(tournamentId, row.getPlayer().id())) {
            if (!canExpand(tournamentId)) throw new InvalidStateException("admin.payments.presence.stale");
            conduct.addTeamFromRegistration(tournamentId, registrationId, false, false);
        }
        conduct.syncPaymentStatusForTournament(tournamentId, Set.of(registrationId));
        return review;
    }

    @Transactional
    public void markArrived(long tournamentId, List<Arrival> arrivals) {
        var event = lock(tournamentId);
        if (!open(event)) throw new InvalidStateException("admin.payments.presence.stale");
        var blocked = blockedPlayers(tournamentId);
        var selected = arrivals.stream().filter(Arrival::arrived).toList();
        var rows = selected.stream().map(arrival -> checkedRegistration(tournamentId, arrival, blocked)).toList();
        var changed = new HashSet<Long>();
        for (int index = 0; index < selected.size(); index++) {
            var row = rows.get(index);
            if (selected.get(index).partnerRow()) {
                registrations.setGuestAttendance(row.getId(), true);
            } else {
                registrations.setPlayerAttendance(row.getId(), true, Boolean.TRUE.equals(row.getParticipationConfirmed()));
            }
            changed.add(row.getId());
        }
        if (changed.isEmpty()) return;
        conduct.syncPaymentStatusForTournament(tournamentId, changed);
        includePresent(tournamentId, payments.getPaymentManagementData(tournamentId));
    }

    public void describe(List<PaymentManagementViewDto> rows) {
        for (var group : groups(rows).values()) {
            if (!complete(group)) continue;
            long arrived = group.stream().filter(row -> Boolean.TRUE.equals(row.getAttended())).count();
            String state = arrived == 2 ? "both" : arrived == 1 ? "one" : "none";
            group.stream().filter(PaymentManagementViewDto::isMainRow).forEach(row -> row.setPairPresence(state));
        }
    }

    private PairRegistration checkedRegistration(long tournamentId, Arrival arrival, Set<Long> blocked) {
        var row = registrations.lock(arrival.registrationId())
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));
        boolean guest = row.getPartner() == null && row.getPartnerFirstName() != null
                && !row.getPartnerFirstName().isBlank();
        if (!row.getTournament().id().equals(tournamentId) || !Boolean.TRUE.equals(row.getIsActive())
                || !Boolean.TRUE.equals(row.getIsDoubleRegistration()) || !MAIN.contains(row.getStatus())
                || !Objects.equals(row.getPairBookingId(), arrival.bookingId())
                || blocked.contains(row.getPlayer().id()) || (arrival.partnerRow() && !guest)) {
            throw new InvalidStateException("admin.payments.presence.stale");
        }
        return row;
    }

    private void includePresent(long tournamentId, List<PaymentManagementViewDto> current) {
        if (!canExpand(tournamentId)) return;
        var occupied = roster.teams(tournamentId).stream()
                .flatMap(team -> Stream.of(team.getPlayer1(), team.getPlayer2()))
                .filter(Objects::nonNull).map(player -> player.getId()).collect(Collectors.toSet());
        for (var group : groups(current).values()) {
            if (!complete(group) || group.stream().anyMatch(row -> !Boolean.TRUE.equals(row.getAttended())
                    || occupied.contains(row.getPlayerId()))) continue;
            var main = group.stream().filter(PaymentManagementViewDto::isMainRow).findFirst().orElseThrow();
            conduct.addTeamFromRegistration(tournamentId, main.getRegistrationId(), false, true);
            conduct.syncPaymentStatusForTournament(tournamentId, Set.of(main.getRegistrationId()));
            group.stream().map(PaymentManagementViewDto::getPlayerId).filter(Objects::nonNull).forEach(occupied::add);
        }
    }

    private boolean canExpand(long tournamentId) {
        return !conduct.isPlayoffStarted(tournamentId) && !roster.hasCircleRounds(tournamentId);
    }

    private boolean open(TournamentCard event) {
        return event.fields().tipo() == TournamentType.AMERICANO_TEAMS
                && Boolean.TRUE.equals(event.isActive())
                && event.fields().estado() != TournamentStatus.FINALIZADO && event.fields().estado() != TournamentStatus.CANCELADO;
    }

    private TournamentCard lock(long tournamentId) {
        return tournaments.lock(tournamentId).orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
    }

    private Set<Long> blockedPlayers(long tournamentId) {
        return roster.teams(tournamentId).stream()
                .filter(team -> team.getStatus() != AmericanoPlayerStatus.ACTIVE)
                .flatMap(team -> Stream.of(team.getPlayer1(), team.getPlayer2()))
                .filter(Objects::nonNull).map(player -> player.getId()).collect(Collectors.toSet());
    }

    private Map<Long, List<PaymentManagementViewDto>> groups(List<PaymentManagementViewDto> rows) {
        return rows.stream().filter(row -> row.getPairGroupId() != null)
                .collect(Collectors.groupingBy(PaymentManagementViewDto::getPairGroupId));
    }

    private boolean complete(List<PaymentManagementViewDto> group) {
        return group.size() == 2 && group.stream().noneMatch(row -> row.isReserve() || row.isSolo())
                && group.stream().anyMatch(row -> row.isMainRow() && row.isDoubleRegistration());
    }
}
