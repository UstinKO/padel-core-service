package com.padle.core.application.telegram;

import com.padle.core.application.identity.AccountOperationRejected;
import com.padle.core.application.league.LeagueOperations;
import java.time.Instant;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.PlayerParticipation.Review;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramApi.Chat;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import com.padle.core.application.telegram.PlayerTelegramApi.Update;
import com.padle.core.application.telegram.PlayerTelegramApi.User;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class PlayerTelegramBotActions implements PlayerTelegramPolling.UpdateHandler {

    public interface Links {
        Optional<Long> bind(String token, long userId, long chatId);
    }
    public interface Participation {
        Review confirmTelegram(UUID id, long actorId, long expectedStart);
    }
    public interface Confirmation {
        void show(Review review, long playerId, Locale locale, long expectedStart, Message original);
    }
    public interface Receipts {
        boolean callback(Callback callback);
        void message(long updateId, Message message);
    }
    public interface Onboarding {
        boolean available();
        void start(long updateId, User user);
        Optional<Long> complete(UUID id, long userId);
        void revoke(long userId);
    }
    public interface Menu {
        boolean home(String key, long userId);
        boolean contact(String key, long userId, String languageCode);
        boolean list(String key, long userId);
        boolean callback(Callback callback);
    }

    private final PlayerTelegramApi api;
    private final PlayerTelegramConnections store;
    private final Links links;
    private final ReceiptStorage players;
    private final TelegramText messages;
    private final PlayerTelegramDelivery delivery;
    private final Participation participation;
    private final java.util.function.LongConsumer summary;
    private final PlayerTelegramAccess access;
    private final ParticipationRequestStore requests;
    private final Confirmation confirmation;
    private final Receipts receipts;
    private final Onboarding onboarding;
    private final Menu menu;
    private final LeagueTelegramLinks leagueEntry;
    private final LeagueOperations leagueOperations;

    @Override
    public void handle(Update update) {
        Optional.ofNullable(update.message()).filter(message -> privateChat(message.chat(), message.from()))
                .ifPresent(message -> command(update.updateId(), message));
        Optional.ofNullable(update.callback()).filter(c -> c.message() != null).ifPresent(callback -> {
            if (privateChat(callback.message().chat(), callback.from())) {
                confirm(callback);
            } else if (callback.data()!=null && callback.data().startsWith("lo:")) {
                leagueVote(update.updateId(), callback);
            }
        });
    }

    private void leagueVote(long updateId, Callback callback) {
        String[] fields = callback.data().split(":", -1);
        if (fields.length!=3 || (!fields[1].equals("j") && !fields[1].equals("x"))) return;
        try {
            var response = leagueOperations.vote(updateId,callback,UUID.fromString(fields[2]),
                    fields[1].equals("j"),Instant.now());
            api.acknowledge(callback.id(),response);
        } catch (IllegalArgumentException malformed) {
            // Кнопка не соответствует ни одному настоящему опросу.
        }
    }

    private boolean privateChat(Chat chat, User user) {
        return chat != null && user != null && "private".equals(chat.type()) && chat.id() == user.id() && user.id() > 0;
    }

    private void command(long updateId, Message message) {
        String text = Optional.ofNullable(message.text()).orElse("").strip();
        if (text.equals("/league")) {
            var locale = store.byUser(message.from().id()).flatMap(c -> players.player(c.playerId()))
                    .map(p -> p.locale()).orElseGet(() -> PlayerTelegramOnboarding.language(message.from().languageCode()));
            var buttons = leagueEntry.buttons(locale).toList();
            if (!buttons.isEmpty()) {
                delivery.replyToPublicCommand("league-menu:" + updateId, message.chat().id(),
                        messages.text("menu.league", locale), buttons);
            }
            return;
        }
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
            summary.accept(message.from().id());
        } else if (text.equals("/start") || text.equals("/help") || text.equals("/contact") || text.equals("/events")) {
            var locale = store.byUser(message.from().id()).flatMap(c -> players.player(c.playerId()))
                    .map(p -> p.locale()).orElse(Locale.forLanguageTag("es"));
            reply(updateId, message, "help", locale);
        } else {
            receipts.message(updateId, message);
        }
    }

    private void reply(long updateId, Message message, String key, Locale locale) {
        delivery.sendOnce("reply:" + updateId, null, null, message.chat().id(), messages.text(key, locale),
                key.equals("help") || key.equals("linked") ? leagueEntry.buttons(locale).toList() : List.of());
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
        } catch (AccountOperationRejected | IllegalArgumentException exception) {
            response = messages.text("unavailable", locale);
        }
        api.acknowledge(callback.id(), response);
    }

    private void confirmLink(Callback callback) {
        var locale=TelegramLocale.forLanguage(callback.from().languageCode());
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
        } catch (AccountOperationRejected | IllegalArgumentException exception) {
            response=messages.text("invalidLink",locale);
        }
        api.acknowledge(callback.id(),response);
    }
}
