package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.PairReplacementNotices;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.persistence.identity.PlayerProfileMapper;
import com.padle.core.persistence.tournament.RegistrationSnapshotMapper;
import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.mapper.TournamentMapper;
import com.padle.core.persistence.tournament.TournamentStorageMapper;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.padelcoreservice.util.AfterCommit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class TournamentNotificationService {

    private final EmailService emailService;
    private final InternalClubReadPort clubReads;
    private final TournamentMapper tournamentMapper;
    private final PlayerProfileMapper profiles;
    private final RegistrationSnapshotMapper registrations;

    public void sendPairTermsNotice(PlayerPadel player, PairTermsService.Offer offer,
                                    Long clubId, RegistrationStatus status) {
        sendPairTermsNotice(profiles.toProfile(player), offer, clubId, status);
    }

    public void sendPairTermsNotice(Profile player, PairTermsService.Offer offer, Long clubId, RegistrationStatus status) {
        String email = player.email();
        if (email == null || email.isBlank() || player.isGuestAccount()) return;
        String name = player.nombre();
        Locale locale = player.locale();
        String club = getClubName(clubId);
        AfterCommit.run(() -> emailService.sendPairTermsEmail(email, name, club, offer,
                status == RegistrationStatus.WAITLIST, locale));
    }

    public void sendPartnerReplacedNotice(Profile player, PairReplacementNotices.Notice notice) {
        String email = player.email();
        if (email == null || email.isBlank() || player.isGuestAccount()) return;
        Locale locale = player.locale();
        AfterCommit.run(() -> emailService.sendPartnerReplacedEmail(email, notice, locale));
    }

    public void sendRegistrationStatusEmail(PlayerPadel player, TournamentDto tournament,
                                            RegistrationStatus status, Integer waitlistPosition) {
        sendRegistrationStatusEmail(profiles.toProfile(player), tournament, status, waitlistPosition);
    }

    public void sendRegistrationStatusEmail(Profile player, TournamentDto tournament,
                                            RegistrationStatus status, Integer waitlistPosition) {
        String email = player.email();
        if (email == null || email.isBlank() || player.isGuestAccount()) return;
        if (status != RegistrationStatus.WAITLIST && status != RegistrationStatus.CONFIRMED) return;

        String name = player.nombre();
        Locale locale = player.locale();
        String date = tournament.getFechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        String time = Optional.ofNullable(tournament.getHoraInicio())
                .map(value -> value.format(DateTimeFormatter.ofPattern("HH:mm"))).orElse("");
        String club = getClubName(tournament.getClubId());
        if (status == RegistrationStatus.WAITLIST) {
            int position = Objects.requireNonNullElse(waitlistPosition, 0);
            AfterCommit.run(() -> emailService.sendWaitlistNotificationEmail(email, name, tournament.getNombre(),
                    date, time, club, position, locale));
        } else {
            AfterCommit.run(() -> emailService.sendTournamentConfirmationEmail(email, name, tournament.getNombre(),
                    date, time, club, tournament.getCancellationDeadlineFormatted(), tournament.getTipo(), locale));
        }
    }

    public void sendNewPartnerInvitation(String email, String partnerName, String mainPlayerName,
                                         TournamentDto tournament, String completionUrl, int expiryHours, Locale locale) {
        try {
            // Получаем данные о турнире
            String dateStr = tournament.getFechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.getHoraInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            String clubName = getClubName(tournament.getClubId());

            emailService.sendNewPartnerInvitationEmail(
                    email,
                    partnerName,
                    mainPlayerName,
                    tournament.getNombre(),
                    dateStr,        // ← передаем дату
                    timeStr,        // ← передаем время
                    clubName,       // ← передаем название клуба
                    completionUrl,
                    expiryHours,
                    locale
            );
        } catch (Exception e) {
            log.error("Error sending new partner invitation email: {}", e.getMessage());
        }
    }

    public void sendMainPlayerNotification(String mainPlayerEmail, String mainPlayerName,
                                           String partnerName, TournamentDto tournament,
                                           RegistrationStatus status, int position, Locale locale) {
        try {
            String dateStr = tournament.getFechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String timeStr = tournament.getHoraInicio().format(DateTimeFormatter.ofPattern("HH:mm"));
            String clubName = getClubName(tournament.getClubId());

            if (status == RegistrationStatus.CONFIRMED) {
                emailService.sendRegistrationConfirmationEmail(
                        mainPlayerEmail,
                        mainPlayerName,
                        tournament.getNombre(),
                        dateStr,
                        timeStr,
                        clubName,
                        tournament.getCancellationDeadlineFormatted(),
                        locale
                );
            } else {
                emailService.sendWaitlistNotificationEmail(
                        mainPlayerEmail,
                        mainPlayerName,
                        tournament.getNombre(),
                        dateStr,
                        timeStr,
                        clubName,
                        position,
                        locale
                );
            }
        } catch (Exception e) {
            log.error("Error sending notification to main player: {}", e.getMessage());
        }
    }

    public void sendGuestRegistrationStatus(View row, String eventName, RegistrationStatus status) {
        if (status == RegistrationStatus.CONFIRMED || status == RegistrationStatus.WAITLIST) {
            var kind = status == RegistrationStatus.CONFIRMED
                    ? GuestPartnerNotice.Kind.CONFIRMED : GuestPartnerNotice.Kind.WAITLIST;
            GuestPartnerNotice.forward(emailService, row.player(), row.partner(), row.pairBookedBy(),
                    row.mainPlayerId(), eventName, kind);
        }
    }

    @Timed(
            name = "double.registration.emails.send",
            description = "Send pair registration status emails",
            tags = {"service=double", "operation=sendEmails"}
    )
    public void sendPairRegistrationEmails(TournamentRegistration mainReg, TournamentRegistration partnerReg) {
        sendPairRegistrationEmails(registrations.toView(mainReg), registrations.toView(partnerReg),
                TournamentStorageMapper.INSTANCE.snapshot(mainReg.getTournament()));
    }

    @Timed(
            name = "double.registration.emails.send",
            description = "Send pair registration status emails",
            tags = {"service=double", "operation=sendEmails"}
    )
    public void sendPairRegistrationEmails(View main, View partner, TournamentCard event) {
        if (main.status() != partner.status()) {
            log.warn("Статусы участников пары различаются, письма не отправлены: {}, {}", main.id(), partner.id());
            return;
        }
        TournamentDto tournament = tournamentMapper.toDto(event);
        sendRegistrationStatusEmail(main.player(), tournament, main.status(), main.waitlistPosition());
        if (partner.player().isGuestAccount()) {
            sendGuestRegistrationStatus(partner, tournament.getNombre(), partner.status());
        } else {
            sendRegistrationStatusEmail(partner.player(), tournament, partner.status(), partner.waitlistPosition());
        }
    }

    private String getClubName(Long clubId) {
        return clubReads.findById(clubId)
                .map(ClubDetails::name)
                .orElse("Club Desconocido");
    }
}
