package com.padle.core.padelcoreservice.telegram;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class TelegramModels {
    private TelegramModels() {}
    public record Connection(long playerId, long userId, long chatId, boolean enabled) {}
    public enum ContactPreference { UNSPECIFIED, TELEGRAM, WHATSAPP }
    public record PreferenceChange(@NotNull ContactPreference preference) {}
    public record InvitationChange(@NotNull Boolean dismissed) {}
    public record LinkStatus(boolean available, boolean connected, ContactPreference preference, boolean eligible,
                             boolean invitationDismissed) {
        public LinkStatus(boolean available, boolean connected, ContactPreference preference, boolean eligible) {
            this(available, connected, preference, eligible, false);
        }
    }
    public record ConnectionStatistics(long registered, long connected, long notConnected,
                                       long whatsapp, long declined, long guests) {}
    public record Link(String url, OffsetDateTime expiresAt) {}
    public record Recipient(long registrationId, long playerId, String name, String response,
                            boolean connected, String delivery, ContactPreference preference) {
        @JsonProperty("manualContact")
        public boolean manualContact() { return !connected; }
    }
    public record Decline(String name, OffsetDateTime respondedAt) {}
    public record Summary(long tournamentId, String name, List<Recipient> participants,
                          String timeZone, List<Decline> declines) {}
    public record Delivery(UUID id, String key, long registrationId, String state) {}
}
