package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.registration.ParticipationDelivery;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.padelcoreservice.util.AfterCommit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class ParticipationRequests extends ParticipationDelivery {
    public ParticipationRequests(ParticipationRequestStore requests, TournamentRegistrations registrations,
                                PlayerProfiles players, EmailService email,
                                @Value("${app.participation.response-email.enabled:false}") boolean responseEmailEnabled) {
        super(requests, registrations, players, (player, row, requestId, guest) -> AfterCommit.run(() ->
                email.sendParticipationRequestEmail(player.email(), row.player().getNombreCompleto(),
                        row.tournamentNombre(), requestId, guest, player.locale())), responseEmailEnabled);
    }
}
