package com.padle.core.application.registration;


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
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@RequiredArgsConstructor
public class PaymentAttendance {
    public interface Participant {
        Long getRegistrationId();
        Long getPairGroupId();
        Long getPlayerId();
        String getPlayerName();
        UUID getPairBookingId();
        Boolean getAttended();
        PaymentStatus getPaymentStatus();
        boolean isPartnerRow();
        boolean isMainRow();
        boolean isDoubleRegistration();
        boolean isReserve();
        boolean isSolo();
    }

    public interface Change {
        Long getRegistrationId();
        Boolean getOriginalAttended();
        PaymentStatus getPaymentStatus();
        boolean isPartnerRow();
    }

    public interface Arrival {
        long registrationId();
        boolean partnerRow();
        UUID bookingId();
        boolean arrived();
    }

    public interface Conduct {
        boolean isPlayoffStarted(Long tournamentId);
        boolean isRegisteredAsTeam(Long tournamentId, Long playerId);
        void syncPaymentStatusForTournament(Long tournamentId, Set<Long> changed);
        com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamState addTeamFromRegistration(
                Long tournamentId, Long registrationId, boolean paid, boolean attended);
    }

    public static final class Missing extends RuntimeException {
        public Missing(String message) { super(message); }
    }

    public static final class Stale extends RuntimeException {
        public Stale(String message) { super(message); }
    }

    private static final Set<RegistrationStatus> MAIN = Set.of(RegistrationStatus.CONFIRMED,
            RegistrationStatus.PARTNER_INVITED, RegistrationStatus.PAIR_REGISTERED);

    private final java.util.function.LongFunction<List<Participant>> rows;
    private final Conduct conduct;
    private final TournamentCardStore tournaments;
    private final PairRegistrations registrations;
    private final TeamPlayoffWrites roster;

    public record Candidate(long registrationId, boolean partnerRow, UUID bookingId,
                            String playerName) { }



    private record Row(long registrationId, boolean partnerRow) {
        static Row of(Participant row) {
            return new Row(row.getRegistrationId(), row.isPartnerRow());
        }
    }

    public List<Candidate> save(long tournamentId, List<? extends Change> updates, Runnable savePayments) {
        var event = lock(tournamentId);
        if (event.fields().tipo() == TournamentType.AMERICANO_TEAMS
                && updates.stream().anyMatch(update -> update.getOriginalAttended() == null)) {
            throw new Stale("admin.payments.presence.stale");
        }
        var before = rows.apply(tournamentId);
        var byRow = before.stream().collect(Collectors.toMap(Row::of, row -> row));
        var newGroups = updates.stream().filter(update -> update.getPaymentStatus() == PaymentStatus.PAID)
                .map(update -> byRow.get(new Row(update.getRegistrationId(), update.isPartnerRow())))
                .filter(Objects::nonNull).filter(row -> row.getPaymentStatus() != PaymentStatus.PAID)
                .map(Participant::getPairGroupId).collect(Collectors.toSet());
        savePayments.run();
        if (!open(event)) return List.of();
        var current = rows.apply(tournamentId);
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

    public List<Candidate> saveAndInclude(long tournamentId, List<? extends Change> updates,
                                          Runnable savePayments, long registrationId) {
        var event = lock(tournamentId);
        if (!open(event)) throw new Stale("admin.payments.presence.stale");
        var row = registrations.find(registrationId)
                .filter(value -> value.getTournament().id().equals(tournamentId))
                .orElseThrow(() -> new Missing("Registration not found"));
        var review = save(tournamentId, updates, savePayments);
        if (!conduct.isRegisteredAsTeam(tournamentId, row.getPlayer().id())) {
            if (!canExpand(tournamentId)) throw new Stale("admin.payments.presence.stale");
            conduct.addTeamFromRegistration(tournamentId, registrationId, false, false);
        }
        conduct.syncPaymentStatusForTournament(tournamentId, Set.of(registrationId));
        return review;
    }

    public void markArrived(long tournamentId, List<? extends Arrival> arrivals) {
        var event = lock(tournamentId);
        if (!open(event)) throw new Stale("admin.payments.presence.stale");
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
        includePresent(tournamentId, this.rows.apply(tournamentId));
    }

    public Map<Long, String> presence(List<Participant> rows) {
        var result = new java.util.HashMap<Long, String>();
        for (var entry : groups(rows).entrySet()) {
            if (!complete(entry.getValue())) continue;
            long arrived = entry.getValue().stream().filter(row -> Boolean.TRUE.equals(row.getAttended())).count();
            result.put(entry.getKey(), arrived == 2 ? "both" : arrived == 1 ? "one" : "none");
        }
        return result;
    }

    private PairRegistration checkedRegistration(long tournamentId, Arrival arrival, Set<Long> blocked) {
        var row = registrations.lock(arrival.registrationId())
                .orElseThrow(() -> new Missing("Registration not found"));
        boolean guest = row.getPartner() == null && row.getPartnerFirstName() != null
                && !row.getPartnerFirstName().isBlank();
        if (!row.getTournament().id().equals(tournamentId) || !Boolean.TRUE.equals(row.getIsActive())
                || !Boolean.TRUE.equals(row.getIsDoubleRegistration()) || !MAIN.contains(row.getStatus())
                || !Objects.equals(row.getPairBookingId(), arrival.bookingId())
                || blocked.contains(row.getPlayer().id()) || (arrival.partnerRow() && !guest)) {
            throw new Stale("admin.payments.presence.stale");
        }
        return row;
    }

    private void includePresent(long tournamentId, List<Participant> current) {
        if (!canExpand(tournamentId)) return;
        var occupied = roster.teams(tournamentId).stream()
                .flatMap(team -> Stream.of(team.getPlayer1(), team.getPlayer2()))
                .filter(Objects::nonNull).map(player -> player.getId()).collect(Collectors.toSet());
        for (var group : groups(current).values()) {
            if (!complete(group) || group.stream().anyMatch(row -> !Boolean.TRUE.equals(row.getAttended())
                    || occupied.contains(row.getPlayerId()))) continue;
            var main = group.stream().filter(Participant::isMainRow).findFirst().orElseThrow();
            conduct.addTeamFromRegistration(tournamentId, main.getRegistrationId(), false, true);
            conduct.syncPaymentStatusForTournament(tournamentId, Set.of(main.getRegistrationId()));
            group.stream().map(Participant::getPlayerId).filter(Objects::nonNull).forEach(occupied::add);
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
        return tournaments.lock(tournamentId).orElseThrow(() -> new Missing("Tournament not found"));
    }

    private Set<Long> blockedPlayers(long tournamentId) {
        return roster.teams(tournamentId).stream()
                .filter(team -> team.getStatus() != AmericanoPlayerStatus.ACTIVE)
                .flatMap(team -> Stream.of(team.getPlayer1(), team.getPlayer2()))
                .filter(Objects::nonNull).map(player -> player.getId()).collect(Collectors.toSet());
    }

    private Map<Long, List<Participant>> groups(List<Participant> rows) {
        return rows.stream().filter(row -> row.getPairGroupId() != null)
                .collect(Collectors.groupingBy(Participant::getPairGroupId));
    }

    private boolean complete(List<Participant> group) {
        return group.size() == 2 && group.stream().noneMatch(row -> row.isReserve() || row.isSolo())
                && group.stream().anyMatch(row -> row.isMainRow() && row.isDoubleRegistration());
    }
}
