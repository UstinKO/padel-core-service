package com.padle.core.application.registration;

import com.padle.core.application.registration.TournamentRegistrations.Placement;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.TournamentCard;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Вызывается внутри транзакции после блокировки строки турнира. */
public class IndividualRegistrationCommand {
    private final TournamentRegistrations registrations;

    public IndividualRegistrationCommand(TournamentRegistrations registrations) {
        this.registrations = registrations;
    }

    public Enrollment enroll(TournamentCard event, long playerId, Optional<View> previous) {
        long tournamentId = event.id();
        int confirmed = registrations.confirmedCount(tournamentId);
        long occupied = previous.isPresent() ? confirmed : registrations.activeCount(tournamentId);
        var placement = occupied < event.fields().cupoMax() ? Placement.confirmed(confirmed + 1)
                : Placement.waiting(registrations.nextWaitlistPosition(tournamentId));
        var now = LocalDateTime.now();
        var saved = previous.map(row -> registrations.reactivate(row.id(), placement, now))
                .orElseGet(() -> registrations.register(tournamentId, playerId, placement, now));
        return new Enrollment(saved, placement);
    }

    public List<Long> promotionCandidates(TournamentCard event) {
        int available = event.fields().cupoMax() - registrations.confirmedCount(event.id());
        if (available <= 0) {
            return List.of();
        }
        var waiting = registrations.waitlist(event.id());
        return waiting.subList(0, Math.min(available, waiting.size()));
    }

    public View promote(long tournamentId, long registrationId) {
        return registrations.promote(registrationId, registrations.confirmedCount(tournamentId) + 1);
    }

    public boolean moveToWaitlist(TournamentCard event, View row) {
        if (registrations.confirmedCount(event.id()) <= 4) {
            return false;
        }
        registrations.place(row.id(), Placement.waiting(registrations.nextWaitlistPosition(event.id())));
        registrations.reorderMain(event.id());
        return true;
    }

    public void moveToMain(TournamentCard event, View row) {
        int position = registrations.confirmedCount(event.id()) + 1;
        if (position > event.fields().cupoMax()) {
            registrations.setCapacity(event.id(), position);
        }
        registrations.place(row.id(), Placement.confirmed(position));
        registrations.reorderMain(event.id());
        registrations.reorderWaitlist(event.id());
    }

    public record Enrollment(View registration, Placement placement) {}
}
