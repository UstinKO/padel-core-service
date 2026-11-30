package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.padelcoreservice.util.AfterCommit;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ParticipationRequests {
    private final ParticipationRequestStore requests;
    private final PlayerRepository players;
    private final EmailService email;

    @Value("${app.participation.response-email.enabled:false}")
    private boolean responseEmailEnabled;

    boolean sendsResponseEmail() {
        return responseEmailEnabled;
    }

    void open(TournamentRegistration row, Trigger trigger) {
        open(row, trigger, row.getPairBookedBy());
    }

    void open(TournamentRegistration row, Trigger trigger, Long bookedBy) {
        open(row, trigger, bookedBy, true);
    }

    void openTelegram(TournamentRegistration row, Trigger trigger) {
        open(row, trigger, row.getPairBookedBy(), false);
    }

    private void open(TournamentRegistration row, Trigger trigger, Long bookedBy, boolean sendEmail) {
        var guest = row.getPlayer().isGuestAccount();
        var recipient = guest
                ? Optional.ofNullable(bookedBy).flatMap(players::findById)
                : Optional.of(row.getPlayer());
        recipient = recipient.filter(PlayerPadel::isActivo).filter(player -> !player.isGuestAccount());
        Long delegateId = guest ? recipient.map(PlayerPadel::getId).orElse(null) : null;
        var opened = requests.open(row.getId(), delegateId, trigger, OffsetDateTime.now());
        if (opened.isEmpty() || !responseEmailEnabled || !sendEmail) return;
        recipient.filter(player -> player.getEmail() != null && !player.getEmail().isBlank()).ifPresent(player -> {
            String to = player.getEmail();
            String participant = row.getPlayer().getNombreCompleto();
            String tournament = row.getTournament().getNombre();
            var locale = player.getLocale();
            var requestId = opened.orElseThrow();
            AfterCommit.run(() -> email.sendParticipationRequestEmail(to, participant, tournament, requestId, guest, locale));
        });
    }

    void close(TournamentRegistration row) {
        requests.close(row.getId(), OffsetDateTime.now());
    }

    Map<Long, Request> current(Collection<TournamentRegistration> rows) {
        return requests.findCurrent(rows.stream().map(TournamentRegistration::getId).toList()).stream()
                .collect(Collectors.toMap(Request::registrationId, Function.identity()));
    }
}
