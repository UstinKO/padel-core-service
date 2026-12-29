package com.padle.core.integrations.telegram;

import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramBotActions;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.registration.PlayerParticipation.Review;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import com.padle.core.application.telegram.TelegramText;
import com.padle.core.application.telegram.TelegramNotifications;
import java.util.List;
import java.util.Locale;

public class PlayerTelegramConfirmation implements PlayerTelegramBotActions.Confirmation {
    private final PlayerTelegramDelivery delivery;
    private final PlayerTelegramApi api;
    private final TelegramText messages;
    private final TelegramReceiptButtons receipts;
    private final String baseUrl;
    private final TelegramNotifications notifications;

    public PlayerTelegramConfirmation(PlayerTelegramDelivery delivery, PlayerTelegramApi api,
            TelegramText messages, TelegramReceiptButtons receipts, String baseUrl, TelegramNotifications notifications) {
        this.delivery = delivery;
        this.api = api;
        this.messages = messages;
        this.receipts = receipts;
        this.baseUrl = baseUrl;
        this.notifications = notifications;
    }

    @Override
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
