package com.padle.core.application.telegram;

import java.time.OffsetDateTime;
import java.util.List;

public record TelegramParticipationSummary(long tournamentId, String name, List<Recipient> participants,
                                           String timeZone, List<Decline> declines) {
    public TelegramParticipationSummary {
        participants = List.copyOf(participants);
        declines = List.copyOf(declines);
    }

    public record Decline(String name, OffsetDateTime respondedAt) {}

    public record Recipient(long registrationId, long playerId, String name, String response,
                            boolean connected, String delivery, PlayerTelegramConnections.Preference preference) {
        public boolean manualContact() {
            return !connected;
        }
    }
}
