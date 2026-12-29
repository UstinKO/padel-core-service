package com.padle.core.application.registration;

import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.SoloRosterTeamStore;
import com.padle.core.application.registration.SoloRoster.Departure;
import com.padle.core.application.registration.SoloRoster.Money;
import com.padle.core.application.registration.SoloRoster.Pair;
import com.padle.core.application.registration.SoloRoster.Participant;
import com.padle.core.application.registration.SoloRosterPayments.Payment;
import com.padle.core.application.tournament.TournamentCard;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class RosterParticipants {
    private final SoloRosterPayments payments;
    private final RegistrationCancellationHistory history;
    private final SoloRosterTeamStore conduct;

    List<Pair> pairs(TournamentCard event, List<PairRegistration> rows) {
        var active = rows.stream().filter(ManagedPairs::eligible)
                .collect(Collectors.toMap(row -> row.getPlayer().id(), row -> row));
        boolean started = !PairBookingTerms.startsAt(event).isAfter(PairBookingTerms.now());
        return active.values().stream().filter(row -> row.getPlayer().id() < row.getPartner().id())
                .filter(row -> active.containsKey(row.getPartner().id()) && ManagedPairs.matches(row, active.get(row.getPartner().id())))
                .map(row -> new Pair(row.getId(), active.get(row.getPartner().id()).getId(),
                        row.getPlayer().getNombreCompleto(), row.getPartner().getNombreCompleto(), started)).toList();
    }

    List<Departure> departures(long eventId, List<PairRegistration> rows) {
        var names = rows.stream().collect(Collectors.toMap(row -> row.getPlayer().id(),
                row -> row.getPlayer().getNombreCompleto(), (first, second) -> first));
        var money = payments.forTournament(eventId).stream().filter(p -> Boolean.TRUE.equals(p.active()))
                .collect(Collectors.groupingBy(Payment::registrationId));
        var entries = history.rosterHistory(eventId);
        var cancelled = entries.stream().map(entry -> new Departure(entry.playerId(),
                names.getOrDefault(entry.playerId(), "#" + entry.playerId()),
                entry.partnerId() == null ? "" : names.getOrDefault(entry.partnerId(), "#" + entry.partnerId()),
                entry.at(), entry.actor(), entry.actorId(), entry.reason(),
                money.getOrDefault(entry.registrationId(), List.of()).stream()
                        .filter(p -> ManualPaymentCommands.isOwnPayment(p.pairBookingId(), p.notes(), entry.bookingId()))
                        .map(RosterParticipants::money).toList()));
        var absences = conduct.teams(eventId).stream().filter(team -> team.status() == AmericanoPlayerStatus.NO_SHOW)
                .flatMap(team -> rows.stream().filter(row -> Boolean.TRUE.equals(row.getIsActive()))
                        .filter(row -> row.getPlayer().id().equals(team.player1Id()) || row.getPlayer().id().equals(team.player2Id()))
                        .filter(row -> entries.stream().noneMatch(e -> e.reason().equals("NO_SHOW") && e.registrationId().equals(row.getId())))
                        .map(row -> new Departure(row.getPlayer().id(), row.getPlayer().getNombreCompleto(),
                                row.getPartner() == null ? "" : row.getPartner().getNombreCompleto(), team.waitingStoppedAt(),
                                "OWNER", null, "NO_SHOW", participant(row).payments())));
        return Stream.concat(cancelled, absences).toList();
    }

    private static Money money(Payment payment) {
        return new Money(payment.id(), payment.amount(), payment.currency(), payment.status().name(),
                payment.method() == null ? "" : payment.method().name(), payment.transactionId(), payment.notes());
    }

    void checkIncoming(PairRegistration kept, long playerId, List<PairRegistration> rows) {
        // При повторной записи одного игрока БД переиспользует его регистрационный ID.
        // Старый платёж на том же booking нельзя автоматически засчитать новому циклу.
        for (var row : rows) {
            if (!row.getPlayer().id().equals(playerId)) continue;
            boolean active = Boolean.TRUE.equals(row.getIsActive());
            for (var payment : payments.forRegistration(row.getId())) {
                if (!Boolean.TRUE.equals(payment.active())) continue;
                boolean sameBooking = ManualPaymentCommands.isOwnPayment(payment.pairBookingId(),
                        payment.notes(), kept.getPairBookingId());
                if (sameBooking && (!active || !ownActivePayment(row, payment))
                        || active && ownActivePayment(row, payment) && kept.hasAcceptedPairTerms()
                        && payment.status() == PaymentStatus.PAID
                        && !kept.getTerms().currency().equalsIgnoreCase(payment.currency())) {
                    throw new SoloRosterException("pair.roster.review");
                }
            }
        }
    }

    BigDecimal ownPaid(PairRegistration row) {
        return payments.forRegistration(row.getId()).stream()
                .filter(payment -> ownActivePayment(row, payment) && payment.status() == PaymentStatus.PAID)
                .map(Payment::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    void retag(PairRegistration row, UUID booking) {
        var ids = payments.forRegistration(row.getId()).stream().filter(payment -> ownActivePayment(row, payment))
                .map(Payment::id).toList();
        payments.setBooking(ids, booking);
    }

    Participant participant(PairRegistration row) {
        var player = row.getPlayer();
        var money = payments.forRegistration(row.getId()).stream().filter(payment -> ownActivePayment(row, payment))
                .map(RosterParticipants::money)
                .toList();
        return new Participant(row.getId(), player.id(), player.getNombreCompleto(), player.nivelJugador().name(),
                row.getStatus().name(), !row.isConfirmed(), Boolean.TRUE.equals(row.getAttended()), money, player.playingSide());
    }

    private boolean ownActivePayment(PairRegistration row, Payment payment) {
        return Boolean.TRUE.equals(payment.active())
                && ManualPaymentCommands.isOwnPayment(payment.pairBookingId(), payment.notes(), row.getPairBookingId());
    }
}
