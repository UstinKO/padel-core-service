package com.padle.core.padelcoreservice.service;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairTournamentRegistration;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.padelcoreservice.util.AfterCommit;
import lombok.RequiredArgsConstructor;

import java.time.format.DateTimeFormatter;
import java.util.function.Supplier;

@RequiredArgsConstructor
class PairRegistrationDelivery implements PairTournamentRegistration.Mail {
    private final EmailService emailService;
    private final InternalClubReadPort clubReads;
    private final Supplier<String> baseUrl;
    private final Supplier<String> adminEmail;

    public void reserve(PairRegistration reg, TournamentCard tournament) {
        String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        String timeStr = tournament.fields().horaInicio() != null
                ? tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"))
                : "";
        String clubName = resolveClubName(tournament.fields().clubId());
        String tournamentUrl = baseUrl.get() + "/torneo/" + tournament.id();

        Profile player = reg.getPlayer();
        if (player.isGuestAccount()) return;
        AfterCommit.run(() -> emailService.sendPartnerReserveEmail(player.email(), player.nombre(),
                tournament.fields().nombre(), dateStr, timeStr, clubName, tournamentUrl, player.locale()));
    }

    private String resolveClubName(Long clubId) {
        if (clubId == null) {
            return "";
        }
        return clubReads.findById(clubId).map(ClubDetails::name).orElse("");
    }

    public void cancelled(PairRegistration reg, TournamentCard tournament) {
        if (reg.getPlayer().isGuestAccount()) {
            GuestPartnerNotice.forward(emailService, reg.getPlayer(), reg.getPartner(), reg.getPairBookedBy(),
                    reg.getMainPlayerId(), tournament.fields().nombre(), GuestPartnerNotice.Kind.CANCELLED);
            return;
        }
        String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        String timeStr = tournament.fields().horaInicio() != null
                ? tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"))
                : "";
        String clubName = resolveClubName(tournament.fields().clubId());

        String email = reg.getPlayer().email();
        String name = reg.getPlayer().nombre();
        var locale = reg.getPlayer().locale();
        String tournamentName = tournament.fields().nombre();
        AfterCommit.run(() -> emailService.sendRegistrationCancelledEmail(
                email, name, tournamentName, dateStr, timeStr, clubName, null, locale));
    }

    public void solo(Profile player, TournamentCard tournament, String soloType) {
        String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        String adminUrl = baseUrl.get() + "/admin/tournaments/" + tournament.id();
        AfterCommit.run(() -> emailService.sendAdminSoloRegistrationNotification(adminEmail.get(),
                player.getNombreCompleto(), player.email(), player.telefono(), player.telegramUsername(),
                tournament.fields().nombre(), dateStr, null, soloType, adminUrl));
    }

    public void looking(Profile searcher, TournamentCard tournament) {
        String date = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        String tournamentUrl = baseUrl.get() + "/torneo/" + tournament.id();
        AfterCommit.run(() -> emailService.sendLookingForPartnerNotification(
                searcher.email(), searcher.getNombreCompleto(), tournament.fields().nombre(),
                date, tournamentUrl, searcher.locale()));
    }

    public void proposal(PairTournamentRegistration.Proposal proposal) {
        String acceptUrl = baseUrl.get() + "/double-registration/accept-pair?token=" + proposal.token();
        AfterCommit.run(() -> emailService.sendPairProposalEmail(proposal.recipient().email(),
                proposal.recipient().getNombreCompleto(), proposal.proposerName(), proposal.tournamentName(),
                proposal.date(), acceptUrl, proposal.recipient().locale()));

    }
}
