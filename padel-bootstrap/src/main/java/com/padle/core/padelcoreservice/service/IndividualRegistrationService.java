package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.IndividualEnrollment;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.CancellationHistory.Scope;
import com.padle.core.application.registration.IndividualRegistrationCommand;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.Placement;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.TournamentRegistrationMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
import com.padle.core.padelcoreservice.util.AfterCommit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.function.BiConsumer;

/** Операции индивидуального состава в транзакции турнирного сценария. */
@Service
@Slf4j
class IndividualRegistrationService implements com.padle.core.web.registration.IndividualRegistrations {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final IndividualEnrollment enrollment;
    private final InternalClubReadPort clubs;
    private final TournamentRegistrationMapper mapper;
    private final RegistrationCancellationService cancellations;
    private final EmailService email;

    public IndividualRegistrationService(TournamentCardStore tournaments, TournamentRegistrations registrations,
            IndividualRegistrationCommand command, PlayerProfiles players, InternalClubReadPort clubs,
            TournamentRegistrationMapper mapper, RegistrationCancellationService cancellations, EmailService email,
            MessageSource messages, CanchaRegistrationPrices prices) {
        this.clubs = clubs;
        this.mapper = mapper;
        this.cancellations = cancellations;
        this.email = email;
        this.enrollment = new IndividualEnrollment(tournaments, registrations, command, players,
                (row, context, reason) -> cancellations.cancelIndividual(row, context, reason),
                new TournamentLevelMessages(messages), prices, new IndividualEnrollment.Notices() {
                    public void registered(Profile player, TournamentCard event, Placement placement) {
                        notifyRegistered(player, event, placement);
                    }

                    public void promoted(View row, TournamentCard event) {
                        notifyPromoted(row, event);
                    }

                    public void waitlisted(View row, TournamentCard event) {
                        notifyPlayer(row, event, GuestPartnerNotice.Kind.WAITLIST, (player, details) -> email.sendMovedToReserveEmail(
                                player.email(), player.nombre(), details.name(), details.date(), details.time(),
                                details.club(), player.locale()));
                    }

                    public void cancelled(View row, TournamentCard event, String reason) {
                        notifyPlayer(row, event, GuestPartnerNotice.Kind.CANCELLED, (player, details) -> email.sendRegistrationCancelledEmail(
                                player.email(), player.nombre(), details.name(), details.date(), details.time(),
                                details.club(), reason, player.locale()));
                    }
                });
    }

    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    @org.springframework.context.annotation.Bean
    IndividualEnrollment individualEnrollment() {
        return enrollment;
    }

    public TournamentRegistrationDto register(long tournamentId, long playerId) {
        return register(tournamentId, playerId, Channel.WEB, null);
    }

    public TournamentRegistrationDto register(long tournamentId, long playerId, Channel channel, Quote quote) {
        try {
            return mapper.toDto(enrollment.register(tournamentId, playerId, channel, quote));
        } catch (IndividualEnrollment.Missing failure) {
            throw new ResourceNotFoundException(failure.getMessage());
        }
    }

    public void promote(TournamentCard event) {
        enrollment.promote(event);
    }

    public void moveToWaitlist(TournamentCard event, View row) {
        try {
            enrollment.moveToWaitlist(event, row);
        } catch (IndividualEnrollment.MinimumRoster failure) {
            throw new InvalidStateException(failure.getMessage());
        }
    }

    public void moveToMain(TournamentCard event, View row) {
        enrollment.moveToMain(event, row);
    }

    public void cancelByPlayer(TournamentCard event, View row, long playerId, String reason, Long expectedVersion) {
        enrollment.cancelByPlayer(event, row, playerId, reason, expectedVersion);
    }

    public void withdraw(TournamentCard event, View row, long actorId, String reason) {
        enrollment.withdraw(event, row, actorId, reason);
    }

    public void deactivate(TournamentCard event, View row) {
        enrollment.deactivate(event, row);
    }

    public void removeByOrganizer(TournamentCard event, View row, Owner owner, String comment) {
        enrollment.removeByOrganizer(event, row, () -> cancellations.organizer(owner, Scope.PARTICIPANT, comment));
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

    private record MailDetails(String name, String date, String time, String club) {}
}
