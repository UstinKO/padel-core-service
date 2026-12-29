package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.registration.PlayerParticipation.Review;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class PlayerTelegramConfirmation {
    private final PlayerTelegramDelivery delivery;
    private final PlayerTelegramApi api;
    private final PlayerTelegramMessages messages;
    private final PlayerTelegramReceipts receipts;
    private final PlayerTelegramNotifications notifications;
    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    public void show(Review review, long playerId, Locale locale, long expectedStart, Message original) {
        if (review.status() != ParticipationStatus.CONFIRMED || review.outdated()) {
            return;
        }
        String key = "confirmed:" + review.requestId() + ":" + expectedStart + ":" + playerId;
        try {
            delivery.sendOnce(key, review.tournamentId(), null, original.chat().id(),
                    messages.text("confirmationMessage", locale, messages.eventName(review.tournamentName(), locale)),
                    review.delegated() ? List.of() : receipts.confirmationActions(review.tournamentId(), playerId, locale));
        } finally {
            var decline = notifications.clinicDeclineButton(review.requestId(), playerId, original.chat().id(), expectedStart, locale)
                    .orElseGet(() -> Button.link(messages.text("cancel", locale), baseUrl + "/players/dashboard"));
            var links = List.of(List.of(
                    Button.link(messages.text("view", locale), baseUrl + "/torneo/" + review.tournamentId()), decline));
            api.editKeyboard(original.chat().id(), original.messageId(), links);
        }
    }
}
