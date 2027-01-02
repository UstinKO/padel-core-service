package com.padle.core.application.receipts;

import com.padle.core.application.receipts.ReceiptData.Player;
import com.padle.core.application.receipts.ReceiptData.State;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.TelegramText;
import java.util.List;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class ReceiptReviewNotifications {
    private final ReceiptStorage storage;
    private final PlayerTelegramConnections connections;
    private final PlayerTelegramDelivery delivery;
    private final TelegramText messages;
    private final Consumer<Runnable> afterCommit;

    public void afterReview(long tournament, ReceiptReview.Outcome outcome) {
        if (!outcome.recorded()) {
            return;
        }
        var receipt = outcome.receipt();
        var locale = storage.player(receipt.playerId()).map(Player::locale).orElseThrow(ReceiptRegistrations::unavailable);
        var text = receipt.state() == State.ACCEPTED
                ? messages.text("receipt.accepted", locale, receipt.eventName())
                : messages.text("receipt.rejected", locale, receipt.eventName(), receipt.rejectionReason());
        afterCommit.accept(() -> connections.connection(receipt.playerId())
                .filter(PlayerTelegramConnections.Connection::enabled).ifPresent(connection ->
                        delivery.sendOnce("receipt-review:" + receipt.id(), tournament, receipt.registrationId(),
                                connection.chatId(), text, List.of())));
    }
}
