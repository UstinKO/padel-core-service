package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.logging.AlertSeverity;
import com.padle.core.padelcoreservice.logging.StructuredAlert;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.padelcoreservice.service.TournamentParticipationService;
import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class PlayerTelegramPoller {
    private static final int INCIDENT_THRESHOLD = 3;

    private final PlayerTelegramApi api;
    private final PlayerTelegramStore store;
    private final PlayerTelegramLinks links;
    private final ReceiptStorage players;
    private final PlayerTelegramMessages messages;
    private final PlayerTelegramDelivery delivery;
    private final TournamentParticipationService participation;
    private final PlayerTelegramSummary summary;
    private final PlayerTelegramAccess access;
    private final ParticipationRequestStore requests;
    private final PlayerTelegramConfirmation confirmation;
    private final PlayerTelegramReceipts receipts;
    private final PlayerTelegramOnboarding onboarding;
    private final PlayerTelegramMenu menu;

    private long consecutiveFailures;
    private boolean incidentOpen;

    public void poll() {
        if (!api.available()) {
            return;
        }
        UUID lease = UUID.randomUUID();
        if (!store.acquirePoll(lease)) {
            return;
        }
        try {
            for (var update : readUpdates(store.offset())) {
                if (!store.advance(lease, store.offset())) {
                    return;
                }
                handle(update);
                if (!store.advance(lease, update.updateId() + 1)) {
                    return;
                }
            }
        } catch (RestClientException exception) {
            log.warn("Telegram: ошибка обработки полученного обновления ({})", PollFailure.from(exception).getMessage());
        } finally {
            store.release(lease);
        }
    }

    private List<Update> readUpdates(long offset) {
        List<Update> updates;
        try {
            updates = api.updates(offset);
        } catch (RestClientException exception) {
            recordFailure(PollFailure.from(exception));
            return List.of();
        }
        if (incidentOpen) {
            StructuredAlert.of(AlertSeverity.RECOVERY, "Опрос игрового бота восстановлен", "PLAYER_TELEGRAM_POLL_RECOVERED")
                    .field("Неудачных попыток подряд", consecutiveFailures).warn(log);
        }
        consecutiveFailures = 0;
        incidentOpen = false;
        return updates;
    }

    private void recordFailure(PollFailure failure) {
        consecutiveFailures++;
        if (!incidentOpen && (failure.immediate() || consecutiveFailures >= INCIDENT_THRESHOLD)) {
            incidentOpen = true;
            StructuredAlert.of(AlertSeverity.APPLICATION_ERROR, "Сбой опроса игрового бота", "PLAYER_TELEGRAM_POLL_FAILED")
                    .field("Причина", failure.getMessage()).field("Неудачных попыток подряд", consecutiveFailures).warn(log);
        } else {
            log.info("Telegram: сбой getUpdates ({}), неудачных попыток подряд {}", failure.getMessage(), consecutiveFailures);
        }
    }

    void handle(Update update) {
        Optional.ofNullable(update.message()).filter(m -> privateChat(m.chat(), m.from()))
                .ifPresent(message -> command(update.updateId(), message));
        Optional.ofNullable(update.callback()).filter(c -> c.message() != null)
                .filter(c -> privateChat(c.message().chat(), c.from())).ifPresent(this::confirm);
    }

    private boolean privateChat(Chat chat, User user) {
        return chat != null && user != null && "private".equals(chat.type()) && chat.id() == user.id() && user.id() > 0;
    }

    private void command(long updateId, Message message) {
        String text = Optional.ofNullable(message.text()).orElse("").strip();
        if (access.pilot() && !text.equals("/stop") && !text.startsWith("/start ") && store.byUser(message.from().id())
                .filter(c -> access.allowsPlayer(c.playerId())).isEmpty()) {
            return;
        }
        if (text.equals("/stop")) {
            onboarding.revoke(message.from().id());
            var connection = store.byUser(message.from().id());
            var locale = connection.flatMap(c -> players.player(c.playerId()))
                    .map(p -> p.locale()).orElse(Locale.forLanguageTag("es"));
            try {
                reply(updateId, message, "stopped", locale);
            } finally {
                connection.ifPresent(c -> store.disconnect(c.playerId()));
            }
        } else if ((text.equals("/contact") || text.equals("/help"))
                && menu.contact("menu-contact:" + updateId, message.from().id(), message.from().languageCode())) {
            return;
        } else if ((text.equals("/start") || text.equals("/start connect"))
                && menu.home("menu-home:" + updateId, message.from().id())) {
            return;
        } else if (text.equals("/events") && menu.list("menu-events:" + updateId, message.from().id())) {
            return;
        } else if ((text.equals("/start") || text.equals("/start connect") || text.equals("/events"))
                && onboarding.available()) {
            onboarding.start(updateId, message.from());
        } else if (text.startsWith("/start ")) {
            var linked = links.bind(text.substring(7).strip(), message.from().id(), message.chat().id());
            var locale = linked.flatMap(players::player).map(p -> p.locale()).orElse(Locale.forLanguageTag("es"));
            if (linked.isEmpty() || !menu.home("reply:" + updateId, message.from().id())) {
                reply(updateId, message, linked.isPresent() ? "linked" : "invalidLink", locale);
            }
        } else if (text.equals("/summary")) {
            summary.forBot(message.from().id());
        } else if (text.equals("/start") || text.equals("/help") || text.equals("/contact") || text.equals("/events")) {
            var locale = store.byUser(message.from().id()).flatMap(c -> players.player(c.playerId()))
                    .map(p -> p.locale()).orElse(Locale.forLanguageTag("es"));
            reply(updateId, message, "help", locale);
        } else {
            receipts.message(updateId, message);
        }
    }

    private void reply(long updateId, Message message, String key, Locale locale) {
        delivery.sendOnce("reply:" + updateId, null, null, message.chat().id(), messages.text(key, locale), List.of());
    }

    private void confirm(Callback callback) {
        if (callback.data()!=null && callback.data().startsWith("l:")) {
            confirmLink(callback);
            return;
        }
        if (menu.callback(callback) || receipts.callback(callback)) {
            return;
        }
        if (callback.data() == null || !callback.data().startsWith("c:")) {
            return;
        }
        var player = store.byUser(callback.from().id()).flatMap(c -> players.player(c.playerId()))
                .filter(p -> p.active() && access.allowsPlayer(p.id()));
        if (access.pilot() && player.isEmpty()) {
            return;
        }
        var locale = player.map(p -> p.locale()).orElse(Locale.forLanguageTag("es"));
        String response = messages.text("unavailable", locale);
        try {
            var parts = callback.data().split(":", -1);
            if (parts.length != 3) {
                api.acknowledge(callback.id(), response);
                return;
            }
            var id = UUID.fromString(parts[1]);
            long expectedStart = Long.parseLong(parts[2], 36);
            if (player.isPresent() && requests.findTournamentId(id).filter(access::allowsEvent).isPresent()) {
                var review = participation.confirmTelegram(id, player.orElseThrow().id(), expectedStart);
                if (review.status() == ParticipationStatus.CONFIRMED && !review.outdated()) {
                    api.acknowledge(callback.id(), messages.text("confirmed", locale));
                    confirmation.show(review, player.orElseThrow().id(), locale, expectedStart, callback.message());
                    return;
                }
            }
        } catch (AccountException | IllegalArgumentException exception) {
            response = messages.text("unavailable", locale);
        }
        api.acknowledge(callback.id(), response);
    }

    private void confirmLink(Callback callback) {
        var locale=PlayerTelegramOnboarding.language(callback.from().languageCode());
        String response=messages.text("invalidLink", locale);
        try {
            var id=UUID.fromString(callback.data().substring(2));
            var player=onboarding.complete(id,callback.from().id()).flatMap(players::player);
            if (player.isPresent()) {
                locale=player.orElseThrow().locale();
                response=messages.text("linked",locale);
                if (!menu.home("onboarding-complete:" + id, callback.from().id())) {
                    delivery.sendOnce("onboarding-complete:"+id,null,null,callback.from().id(),response,List.of());
                }
                api.editKeyboard(callback.message().chat().id(),callback.message().messageId(),List.of());
            }
        } catch (AccountException | IllegalArgumentException exception) {
            response=messages.text("invalidLink",locale);
        }
        api.acknowledge(callback.id(),response);
    }
}
