package com.padle.core.application.telegram;

import java.util.List;

public record TelegramParticipationSummary(long tournamentId, String name, List<Recipient> participants) {
    public TelegramParticipationSummary {
        participants = List.copyOf(participants);
    }

    public record Recipient(long registrationId, long playerId, String name, String response,
                            boolean connected, String delivery, PlayerTelegramConnections.Preference preference) {
        public boolean manualContact() {
            return !connected;
        }
    }
}
