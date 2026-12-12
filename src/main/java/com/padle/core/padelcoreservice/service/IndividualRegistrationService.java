package com.padle.core.padelcoreservice.service;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.CancellationHistory.Reason;
import com.padle.core.application.registration.CancellationHistory.Scope;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.Placement;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.mapper.TournamentRegistrationMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.cancellation.CancellationContext;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
import com.padle.core.padelcoreservice.util.AfterCommit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.stream.IntStream;

/** Операции индивидуального состава в транзакции турнирного сценария. */
@Service
@RequiredArgsConstructor
@Slf4j
class IndividualRegistrationService {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final TournamentCardStore tournaments;
    private final TournamentRegistrations registrations;
    private final PlayerProfiles players;
    private final InternalClubReadPort clubs;
    private final TournamentRegistrationMapper mapper;
    private final RegistrationCancellationService cancellations;
    private final EmailService email;
    private final MessageSource messages;
    private final CanchaRegistrationPrices prices;

    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    TournamentRegistrationDto register(long tournamentId, long playerId) {
        return register(tournamentId, playerId, Channel.WEB, null);
    }

    TournamentRegistrationDto register(long tournamentId, long playerId, Channel channel, Quote quote) {
        var event = tournaments.lock(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found with id: " + tournamentId));
        var fields = event.fields();
        if (fields.modalidad() == Modalidad.DOBLES) {
            throw new TournamentRegistrationException(message("registration.reserve.use_doubles"));
        }
        var player = players.findById(playerId)
                .orElseThrow(() -> new ResourceNotFoundException("Player not found with id: " + playerId));
        if (!player.hasValidContact()) {
            throw new TournamentRegistrationException(message("contact.validation.PHONE_REQUIRED"));
        }
        TournamentLevelPolicy.assertEligible(fields.tipo(), fields.categoriaNivel(), player.nivelJugador(),
                messages, LocaleContextHolder.getLocale());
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
        int confirmed = registrations.confirmedCount(tournamentId);
        long occupied = previous.isPresent() ? confirmed : registrations.activeCount(tournamentId);
        var placement = occupied < fields.cupoMax() ? Placement.confirmed(confirmed + 1)
                : Placement.waiting(registrations.nextWaitlistPosition(tournamentId));
        var now = LocalDateTime.now();
        var saved = previous.map(row -> registrations.reactivate(row.id(), placement, now))
                .orElseGet(() -> registrations.register(tournamentId, playerId, placement, now));
        prices.registered(event, saved, channel, price);
        var dto = mapper.toDto(saved);
        notifyRegistered(player, event, placement);
        return dto;
    }

    void promote(TournamentCard event) {
        int confirmed = registrations.confirmedCount(event.id());
        int available = event.fields().cupoMax() - confirmed;
        if (available <= 0) {
            return;
        }
        var waiting = registrations.waitlist(event.id());
        IntStream.range(0, Math.min(available, waiting.size())).forEach(index -> {
            var previous = registrations.find(waiting.get(index)).orElseThrow();
            prices.promoted(event, previous);
            var promoted = registrations.promote(waiting.get(index), registrations.confirmedCount(event.id()) + 1);
            notifyPromoted(promoted, event);
        });
        if (!waiting.isEmpty()) {
            registrations.reorderMain(event.id());
        }
    }

    void moveToWaitlist(TournamentCard event, View row) {
        if (registrations.confirmedCount(event.id()) <= 4) {
            throw new InvalidStateException("No se puede mover al último jugador. El torneo necesita al menos 4 jugadores.");
        }
        registrations.place(row.id(), Placement.waiting(registrations.nextWaitlistPosition(event.id())));
        prices.movedToReserve(event, row);
        registrations.reorderMain(event.id());
        notifyPlayer(row, event, GuestPartnerNotice.Kind.WAITLIST, (player, details) -> email.sendMovedToReserveEmail(
                player.email(), player.nombre(), details.name(), details.date(), details.time(),
                details.club(), player.locale()));
    }

    void moveToMain(TournamentCard event, View row) {
        prices.promoted(event, row);
        int position = registrations.confirmedCount(event.id()) + 1;
        if (position > event.fields().cupoMax()) {
            registrations.setCapacity(event.id(), position);
        }
        registrations.place(row.id(), Placement.confirmed(position));
        registrations.reorderMain(event.id());
        registrations.reorderWaitlist(event.id());
        notifyPromoted(row, event);
    }

    void cancelByPlayer(TournamentCard event, View row, long playerId, String reason, Long expectedVersion) {
        if (!Boolean.TRUE.equals(row.isActive())) {
            return;
        }
        if (expectedVersion != null && !expectedVersion.equals(row.cancellationVersion())) {
            throw new TournamentRegistrationException(message("registration.cancellation.changed"));
        }
        var fields = event.fields();
        var deadline = Objects.requireNonNullElseGet(fields.deadlineCancelacion(),
                () -> fields.fechaInicio().atTime(fields.horaInicio()).minusHours(24));
        if (!LocalDateTime.now().isBefore(deadline)) {
            throw new TournamentRegistrationException("Cannot cancel registration after deadline");
        }
        withdraw(event, row, playerId, reason);
    }

    void withdraw(TournamentCard event, View row, long actorId, String reason) {
        cancel(event, row, CancellationContext.participant(actorId, Scope.PARTICIPANT, Reason.PARTICIPANT_WITHDRAWAL), reason);
        if (row.status() == RegistrationStatus.CONFIRMED || row.status() == RegistrationStatus.PAIR_REGISTERED) {
            promote(event);
            registrations.reorderMain(event.id());
        }
    }

    void deactivate(TournamentCard event, View row) {
        cancellations.cancelIndividual(row, CancellationContext.deactivation(), null);
        if (row.status() == RegistrationStatus.CONFIRMED || row.status() == RegistrationStatus.PAIR_REGISTERED) {
            promote(event);
        }
    }

    void removeByOrganizer(TournamentCard event, View row, Owner owner, String comment) {
        if (!Boolean.TRUE.equals(row.isActive())) {
            return;
        }
        cancel(event, row, cancellations.organizer(owner, Scope.PARTICIPANT, comment), "Eliminado por el organizador");
        if (row.status() == RegistrationStatus.CONFIRMED) {
            promote(event);
        }
        registrations.reorderMain(event.id());
    }

    private void cancel(TournamentCard event, View row, CancellationContext context, String reason) {
        if (!cancellations.cancelIndividual(row, context, reason)) {
            return;
        }
        notifyPlayer(row, event, GuestPartnerNotice.Kind.CANCELLED, (player, details) -> email.sendRegistrationCancelledEmail(
                player.email(), player.nombre(), details.name(), details.date(), details.time(),
                details.club(), reason, player.locale()));
    }

    private void notifyRegistered(Profile player, TournamentCard event, Placement placement) {
        queueMail(player, event, (recipient, details) -> {
            if (placement.status() == RegistrationStatus.CONFIRMED) {
                email.sendTournamentConfirmationEmail(recipient.email(), recipient.nombre(),
                        details.name(), details.date(), details.time(), details.club(),
                        event.cancellationDeadlineFormatted(), event.fields().tipo(), recipient.locale());
            } else {
                email.sendWaitlistNotificationEmail(recipient.email(), recipient.nombre(),
                        details.name(), details.date(), details.time(), details.club(), placement.waitlistPosition(), recipient.locale());
            }
        });
    }

    private void notifyPromoted(View row, TournamentCard event) {
        String url = "%s/torneo/%d".formatted(baseUrl, event.id());
        notifyPlayer(row, event, GuestPartnerNotice.Kind.CONFIRMED, (player, details) -> email.sendWaitlistAutoConfirmEmail(
                player.email(), player.nombre(), details.name(), details.date(), details.time(),
                details.club(), url, player.locale()));
    }

    private void notifyPlayer(View row, TournamentCard event, GuestPartnerNotice.Kind kind,
                              BiConsumer<Profile, MailDetails> send) {
        if (row.player().isGuestAccount()) {
            GuestPartnerNotice.forward(email, row.player(), row.partner(), row.pairBookedBy(),
                    row.mainPlayerId(), event.fields().nombre(), kind);
            return;
        }
        queueMail(row.player(), event, send);
    }

    private void queueMail(Profile player, TournamentCard event, BiConsumer<Profile, MailDetails> send) {
        try {
            var fields = event.fields();
            String club = clubs.findById(fields.clubId()).map(ClubDetails::name).orElse("Club");
            var details = new MailDetails(fields.nombre(), fields.fechaInicio().format(DATE),
                    fields.horaInicio().format(TIME), club);
            AfterCommit.run(() -> send.accept(player, details));
        } catch (RuntimeException exception) {
            log.error("Не удалось подготовить уведомление об изменении регистрации", exception);
        }
    }

    private String message(String key) {
        return messages.getMessage(key, null, LocaleContextHolder.getLocale());
    }

    private record MailDetails(String name, String date, String time, String club) {}
}
