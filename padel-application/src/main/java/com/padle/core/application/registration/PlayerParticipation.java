package com.padle.core.application.registration;

import java.util.UUID;

/** Модели личного ответа для сайта и Telegram. */
public final class PlayerParticipation {
    private PlayerParticipation() {}

    public enum Decision { CONFIRM, DECLINE }

    public record RequestSummary(UUID requestId, Long registrationId, Long playerId, String playerName,
                                 ParticipationStatus status, boolean delegated) {}

    public record Review(UUID requestId, Long tournamentId, String tournamentName, String playerName,
                         ParticipationStatus status, boolean delegated, boolean canRespond, boolean canDecline,
                         boolean expired, boolean outdated) {}
}
