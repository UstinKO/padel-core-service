package com.padle.core.application.registration;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;
import com.padle.core.application.registration.CancellationHistory.Reason;
import com.padle.core.application.registration.CancellationHistory.Scope;
import com.padle.core.application.registration.TournamentRegistrations.Placement;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.function.Supplier;

/** Индивидуальный состав и очереди изменяются в транзакции вызывающего сценария турнира. */
@RequiredArgsConstructor
public class IndividualEnrollment {
    public interface Notices {
        void registered(Profile player, TournamentCard event, Placement placement);
        void promoted(View row, TournamentCard event);
        void waitlisted(View row, TournamentCard event);
        void cancelled(View row, TournamentCard event, String reason);
    }

    public interface Journal {
        boolean cancelIndividual(View row, CancellationContext context, String reason);
    }

    public static final class Missing extends RuntimeException {
        public Missing(String message) { super(message); }
    }

    public static final class MinimumRoster extends RuntimeException {
        public MinimumRoster(String message) { super(message); }
    }

    private final TournamentCardStore tournaments;
    private final TournamentRegistrations registrations;
    private final IndividualRegistrationCommand registrationCommand;
    private final PlayerProfiles players;
    private final Journal cancellations;
    private final RegistrationMessages messages;
    private final CanchaRegistrationCharges prices;
    private final Notices notices;

    public View register(long tournamentId, long playerId, Channel channel, Quote quote) {
        var event = tournaments.lock(tournamentId)
                .orElseThrow(() -> new Missing("Tournament not found with id: " + tournamentId));
        var fields = event.fields();
        if (fields.modalidad() == Modalidad.DOBLES) {
            throw new TournamentRegistrationException(messages.message("registration.reserve.use_doubles"));
        }
        var player = players.findById(playerId)
                .orElseThrow(() -> new Missing("Player not found with id: " + playerId));
        if (!player.hasValidContact()) {
            throw new TournamentRegistrationException(messages.message("contact.validation.PHONE_REQUIRED"));
        }
        messages.requireLevel(fields.tipo(), fields.categoriaNivel(), player.nivelJugador());
        if (!event.isActive()) {
            throw new TournamentRegistrationException("Tournament is not active");
        }
        if (fields.estado() != TournamentStatus.PUBLICADO && fields.estado() != TournamentStatus.REGISTRO_ABIERTO) {
            throw new TournamentRegistrationException(
                    "Registration is not open for this tournament. Current status: " + fields.estado());
        }
        if (fields.fechaInicio().isBefore(LocalDate.now())) {
            throw new TournamentRegistrationException("Tournament has already started");
        }

        var previous = registrations.forPlayer(tournamentId, playerId);
        if (previous.filter(row -> Boolean.TRUE.equals(row.isActive())).isPresent()) {
            throw new TournamentRegistrationException("Ya estás registrado en este torneo");
        }
        var price = prices.prepare(event, quote, channel, playerId);
        var enrollment = registrationCommand.enroll(event, playerId, previous);
        var saved = enrollment.registration();
        var placement = enrollment.placement();
        prices.registered(event, saved, channel, price);
        notices.registered(player, event, placement);
        return saved;
    }

    public void promote(TournamentCard event) {
        var waiting = registrationCommand.promotionCandidates(event);
        for (long registrationId : waiting) {
            var previous = registrations.find(registrationId).orElseThrow();
            prices.promoted(event, previous);
            var promoted = registrationCommand.promote(event.id(), registrationId);
            notices.promoted(promoted, event);
        }
        if (!waiting.isEmpty()) {
            registrations.reorderMain(event.id());
        }
    }

    public void moveToWaitlist(TournamentCard event, View row) {
        if (!registrationCommand.moveToWaitlist(event, row)) {
            throw new MinimumRoster("No se puede mover al último jugador. El torneo necesita al menos 4 jugadores.");
        }
        prices.movedToReserve(event, row);
        notices.waitlisted(row, event);
    }

    public void moveToMain(TournamentCard event, View row) {
        prices.promoted(event, row);
        registrationCommand.moveToMain(event, row);
        notices.promoted(row, event);
    }

    public void cancelByPlayer(TournamentCard event, View row, long playerId, String reason, Long expectedVersion) {
        if (!Boolean.TRUE.equals(row.isActive())) {
            return;
        }
        if (PlayerCancellationPolicy.versionChanged(row.isActive(), row.cancellationVersion(), expectedVersion)) {
            throw new TournamentRegistrationException(messages.message("registration.cancellation.changed"));
        }
        if (!PlayerCancellationPolicy.beforeDeadline(event, LocalDateTime.now())) {
            throw new TournamentRegistrationException("Cannot cancel registration after deadline");
        }
        withdraw(event, row, playerId, reason);
    }

    public void withdraw(TournamentCard event, View row, long actorId, String reason) {
        cancel(event, row, CancellationContext.participant(actorId, Scope.PARTICIPANT, Reason.PARTICIPANT_WITHDRAWAL), reason);
        if (row.status() == RegistrationStatus.CONFIRMED || row.status() == RegistrationStatus.PAIR_REGISTERED) {
            promote(event);
            registrations.reorderMain(event.id());
        }
    }

    public void deactivate(TournamentCard event, View row) {
        cancellations.cancelIndividual(row, CancellationContext.deactivation(), null);
        if (row.status() == RegistrationStatus.CONFIRMED || row.status() == RegistrationStatus.PAIR_REGISTERED) {
            promote(event);
        }
    }

    public void removeByOrganizer(TournamentCard event, View row, Supplier<CancellationContext> organizer) {
        if (!Boolean.TRUE.equals(row.isActive())) {
            return;
        }
        cancel(event, row, organizer.get(), "Eliminado por el organizador");
        if (row.status() == RegistrationStatus.CONFIRMED) {
            promote(event);
        }
        registrations.reorderMain(event.id());
    }

    private void cancel(TournamentCard event, View row, CancellationContext context, String reason) {
        if (!cancellations.cancelIndividual(row, context, reason)) {
            return;
        }
        notices.cancelled(row, event, reason);
    }
}
