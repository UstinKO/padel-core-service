package com.padle.core.padelcoreservice.telegram;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class TelegramConfirmationModels {
    private TelegramConfirmationModels() {}

    public record Message(long registrationId, String playerName, String language, String text) {}
    public record Preview(UUID draftId, Instant expiresAt, int total, List<Message> messages) {}
    public record Edit(long registrationId, @NotBlank @Size(max = 4096) String text) {}
    public record Send(@NotNull UUID draftId, @AssertTrue boolean confirmed,
                       @NotNull @Size(min = 1, max = 500) List<@NotNull @Valid Edit> messages) {}
}
