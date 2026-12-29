package com.padle.core.application.telegram;

import com.padle.core.application.receipts.ReceiptData.Registration;
import com.padle.core.application.registration.PlayerEventOverview;
import com.padle.core.application.registration.PlayerEventOverview.Entry;
import com.padle.core.application.registration.PlayerEventOverview.ParticipationAction;
import com.padle.core.application.registration.PlayerParticipation.Review;
import com.padle.core.application.tournament.TournamentStatus;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TelegramMenuActions {
    Optional<Long> linkedPlayer(long userId);
    Optional<String> menuSession(long userId);
    List<Registration> receiptChoices(long playerId);
    PlayerEventOverview overview(long playerId);
    boolean hasActivePartner(long eventId, long playerId);
    boolean canReplaceCurrentPartner(long eventId, long playerId);
    Review confirm(UUID requestId, long playerId, long expectedStart);
    void decline(UUID requestId, long playerId, long expectedStart);
    void withdraw(long playerId, long registrationId, long version, long expectedStart);
    boolean declineClinic(long playerId, long registrationId, long version, long expectedStart);

    static String eventCallback(String action, long registrationId, long version, long expectedStart, String session) {
        return "m:" + action + ":" + Long.toString(registrationId, 36) + ":" + Long.toString(version, 36)
                + ":" + Long.toString(expectedStart, 36) + ":" + session;
    }

    static boolean participationOpen(Entry entry) {
        return entry.event().startsAt().isAfter(OffsetDateTime.now())
                && entry.event().status() != TournamentStatus.FINALIZADO
                && entry.event().status() != TournamentStatus.CANCELADO;
    }

    static boolean canDecline(Entry entry) {
        return participationOpen(entry) && entry.participation().stream().anyMatch(row -> !row.delegated()
                && row.availableActions().contains(ParticipationAction.DECLINE));
    }
}
