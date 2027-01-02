package com.padle.core.integrations.notification;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.conduct.americano.AmericanoEnrollment;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.padelcoreservice.service.EmailService;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Consumer;

public class AmericanoEnrollmentMail implements AmericanoEnrollment.Notices {
    private static final System.Logger LOG = System.getLogger(AmericanoEnrollmentMail.class.getName());
    private final InternalClubReadPort clubReads;
    private final EmailService emailService;
    private final Consumer<Runnable> afterCommit;

    public AmericanoEnrollmentMail(InternalClubReadPort clubReads, EmailService emailService, Consumer<Runnable> afterCommit) {
        this.clubReads = clubReads;
        this.emailService = emailService;
        this.afterCommit = afterCommit;
    }

    @Override public void registered(Profile player, TournamentCard tournament,
                                              RegistrationStatus status, int position) {
        try {
            String clubName = getClubName(tournament.fields().clubId());
            String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"));

            if (status == RegistrationStatus.CONFIRMED) {
                emailService.sendTournamentConfirmationEmail(
                        player.email(), player.nombre(), tournament.fields().nombre(),
                        dateStr, timeStr, clubName, tournament.cancellationDeadlineFormatted(), tournament.fields().tipo(), player.locale());
            } else {
                emailService.sendWaitlistNotificationEmail(
                        player.email(), player.nombre(), tournament.fields().nombre(),
                        dateStr, timeStr, clubName, position, player.locale());
            }
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.ERROR, "Error sending registration notification: {}", e.getMessage());
        }
    }

    @Override public void promoted(Profile player, TournamentCard tournament) {
        try {
            String email = player.email();
            String name = player.nombre();
            var locale = player.locale();
            String tournamentName = tournament.fields().nombre();
            String clubName = getClubName(tournament.fields().clubId());
            String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            String deadline = tournament.cancellationDeadlineFormatted();
            afterCommit.accept(() -> emailService.sendTournamentConfirmationEmail(
                    email, name, tournamentName, dateStr, timeStr, clubName, deadline, tournament.fields().tipo(), locale));
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.ERROR, "Не удалось подготовить уведомление об изменении регистрации", e);
        }
    }

    @Override public void cancelled(Profile player, TournamentCard tournament, String reason) {
        try {
            String email = player.email();
            String name = player.nombre();
            var locale = player.locale();
            String tournamentName = tournament.fields().nombre();
            String clubName = getClubName(tournament.fields().clubId());
            String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            afterCommit.accept(() -> emailService.sendRegistrationCancelledEmail(
                    email, name, tournamentName, dateStr, timeStr, clubName, reason, locale));
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.ERROR, "Не удалось подготовить уведомление об изменении регистрации", e);
        }
    }

    private String getClubName(Long clubId) {
        return clubReads.findById(clubId)
                .map(ClubDetails::name)
                .orElse("Club Desconocido");
    }
}
