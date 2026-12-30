package com.padle.core.integrations.email;

import com.padle.core.application.notification.GuestReminder;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairTournamentRegistration;
import com.padle.core.application.registration.SoloRosterCommands;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.padelcoreservice.service.EmailService;
import java.time.format.DateTimeFormatter;
import java.util.function.Consumer;

public final class SoloRosterMail implements SoloRosterCommands.Notices {
    private final PairTournamentRegistration.Notices pairs;
    private final EmailService mail;
    private final PairRosterMail.GuestNotices guestNotices;
    private final Consumer<Runnable> afterCommit;

    public SoloRosterMail(PairTournamentRegistration.Notices pairs, EmailService mail,
                          PairRosterMail.GuestNotices guestNotices, Consumer<Runnable> afterCommit) {
        this.pairs = pairs;
        this.mail = mail;
        this.guestNotices = guestNotices;
        this.afterCommit = afterCommit;
    }

    @Override
    public void pairRegistered(View main, View partner, TournamentCard event) {
        afterCommit.accept(() -> pairs.sendPairRegistrationEmails(main, partner, event));
    }

    @Override
    public void updated(PairRegistration row, TournamentCard event) {
        var player = row.getPlayer();
        if (player.isGuestAccount() || player.email() == null || player.email().isBlank()) return;
        String partner = row.getPartner() == null ? "" : row.getPartner().getNombreCompleto();
        afterCommit.accept(() -> mail.sendRosterUpdate(player.email(), player.nombre(), event.fields().nombre(),
                partner, row.isConfirmed(), player.locale()));
    }

    @Override
    public void removed(PairRegistration row, TournamentCard event) {
        var player = row.getPlayer();
        var fields = event.fields();
        if (player.isGuestAccount()) {
            guestNotices.send(row, fields.nombre(), GuestReminder.Kind.CANCELLED);
        } else {
            String date = fields.fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            String time = fields.horaInicio().toString();
            afterCommit.accept(() -> mail.sendRegistrationCancelledEmail(player.email(), player.nombre(),
                    fields.nombre(), date, time, "", null, player.locale()));
        }
    }
}
