package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PlayerEventHistory;
import com.padle.core.application.registration.PlayerEventOverview;
import com.padle.core.web.player.ParticipationFailures;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PlayerEventsService {
    private final PlayerEventHistory events;

    public PlayerEventOverview overview(long playerId) {
        return ParticipationFailures.inWeb(() -> events.overview(playerId));
    }

    public void withdraw(long playerId, long registrationId, long version) {
        ParticipationFailures.inWeb(() -> events.withdraw(playerId, registrationId, version));
    }

    public void withdrawTelegram(long playerId, long registrationId, long version, long expectedStart) {
        ParticipationFailures.inWeb(() -> events.withdrawTelegram(playerId, registrationId, version, expectedStart));
    }

    public boolean declineClinicTelegram(long playerId, long registrationId, long version, long expectedStart) {
        return ParticipationFailures.inWeb(() -> events.declineClinicTelegram(playerId, registrationId, version, expectedStart));
    }

    public void changeContactVisibility(long playerId, long registrationId, long version, boolean shareContacts) {
        ParticipationFailures.inWeb(() -> events.changeContactVisibility(playerId, registrationId, version, shareContacts));
    }
}
