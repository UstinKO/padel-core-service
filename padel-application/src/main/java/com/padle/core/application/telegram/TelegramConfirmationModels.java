package com.padle.core.application.telegram;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class TelegramConfirmationModels {
    private TelegramConfirmationModels() {}

    public record Message(long registrationId, String playerName, String language, String text) {}
    public record Preview(UUID draftId, Instant expiresAt, int total, List<Message> messages) {}
    public record Edit(long registrationId, String text) {}
    public record Send(UUID draftId, boolean confirmed,
                       List<Edit> messages) {}
}
