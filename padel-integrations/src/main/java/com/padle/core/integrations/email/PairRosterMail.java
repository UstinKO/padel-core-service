package com.padle.core.integrations.email;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.identity.PlayerIdentity;
import com.padle.core.application.notification.GuestReminder;
import com.padle.core.application.registration.PairBookingTerms;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.padelcoreservice.service.EmailService;
import java.time.format.DateTimeFormatter;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class PairRosterMail {
    public interface GuestNotices {
        void send(PairRegistration registration, String eventName, GuestReminder.Kind kind);
    }

    private static final Logger log = LoggerFactory.getLogger(PairRosterMail.class);
    private final EmailService emailService;
    private final InternalClubReadPort clubReads;
    private final GuestNotices guestNotices;
    private final Consumer<Runnable> afterCommit;
    private final String baseUrl;

    public PairRosterMail(EmailService emailService, InternalClubReadPort clubReads, GuestNotices guestNotices,
                         Consumer<Runnable> afterCommit, String baseUrl) {
        this.emailService = emailService;
        this.clubReads = clubReads;
        this.guestNotices = guestNotices;
        this.afterCommit = afterCommit;
        this.baseUrl = baseUrl;
    }

    public void promoted(PairRegistration registration, TournamentCard tournament) {
        var player = registration.getPlayer();
        if (player.isGuestAccount()) {
            guestNotices.send(registration, tournament.fields().nombre(), GuestReminder.Kind.CONFIRMED);
            return;
        }
        try {
            String email = player.email();
            String name = player.nombre();
            var locale = player.locale();
            String tournamentName = tournament.fields().nombre();
            String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            String clubName = resolveClubName(tournament.fields().clubId());
            String tournamentUrl = "%s/torneo/%d".formatted(baseUrl, tournament.id());
            afterCommit.accept(() -> emailService.sendWaitlistAutoConfirmEmail(
                    email, name, tournamentName, dateStr, timeStr, clubName, tournamentUrl, locale));
        } catch (Exception e) {
            log.error("Не удалось подготовить уведомление об изменении регистрации", e);
        }
    }

    public void cancelled(PairRegistration registration, TournamentCard tournament, String reason,
                                                PairBookingTerms.Cancellation quote) {
        var player = registration.getPlayer();
        if (player.isGuestAccount()) {
            guestNotices.send(registration, tournament.fields().nombre(), GuestReminder.Kind.CANCELLED);
            return;
        }
        try {
            String email = player.email();
            String name = player.nombre();
            var locale = player.locale();
            String tournamentName = tournament.fields().nombre();
            String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            String clubName = resolveClubName(tournament.fields().clubId());
            afterCommit.accept(() -> {
                if (quote == null) {
                    emailService.sendRegistrationCancelledEmail(email, name, tournamentName, dateStr, timeStr, clubName, reason, locale);
                } else if (!PlayerIdentity.isGuestEmail(email)) {
                    emailService.sendPairCancellationEmail(email, name, tournamentName, dateStr, timeStr, clubName, quote, locale);
                }
            });
        } catch (Exception e) {
            log.error("Не удалось подготовить уведомление об изменении регистрации", e);
        }
    }

    public void movedToReserve(PairRegistration registration, TournamentCard tournament) {
        var player = registration.getPlayer();
        if (player.isGuestAccount()) {
            guestNotices.send(registration, tournament.fields().nombre(), GuestReminder.Kind.WAITLIST);
            return;
        }
        try {
            String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            String clubName = resolveClubName(tournament.fields().clubId());

            emailService.sendMovedToReserveEmail(
                    player.email(),
                    player.nombre(),
                    tournament.fields().nombre(),
                    dateStr,
                    timeStr,
                    clubName,
                    player.locale()
            );
            log.info("Moved-to-reserve email sent to {}", player.email());
        } catch (Exception e) {
            log.error("Error sending moved-to-reserve email: {}", e.getMessage(), e);
        }
    }

    private String resolveClubName(Long clubId) {
        return clubReads.findById(clubId)
                .map(ClubDetails::name)
                .orElseGet(() -> {
                    log.warn("Club not found for id: {}", clubId);
                    return "Club";
                });
    }
}
