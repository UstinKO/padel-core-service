package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.padelcoreservice.config.PlayerTelegramMenuProperties;
import com.padle.core.padelcoreservice.dto.ParticipationDtos.Decision;
import com.padle.core.padelcoreservice.dto.PlayerEvents.Action;
import com.padle.core.padelcoreservice.dto.PlayerEvents.Entry;
import com.padle.core.padelcoreservice.dto.PlayerEvents.Mode;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.receipts.ReceiptRegistrations;
import com.padle.core.padelcoreservice.service.PlayerEventsService;
import com.padle.core.padelcoreservice.service.TournamentParticipationService;
import com.padle.core.padelcoreservice.telegram.TelegramModels.Button;
import com.padle.core.padelcoreservice.telegram.TelegramModels.Callback;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class PlayerTelegramMenu {
    private static final int PAGE_SIZE = 5;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm 'UTC'xxx");
    private final PlayerTelegramStore connections;
    private final PlayerRepository players;
    private final PlayerTelegramAccess access;
    private final PlayerEventsService events;
    private final TournamentParticipationService participation;
    private final TournamentRegistrationRepository registrations;
    private final ReceiptRegistrations receiptRegistrations;
    private final PlayerTelegramReceipts receipts;
    private final PlayerTelegramMessages messages;
    private final PlayerTelegramDelivery delivery;
    private final PlayerTelegramApi api;
    private final PlayerTelegramMenuProperties properties;
    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    public boolean home(String key, long userId) {
        return player(userId).map(player -> {
            send(key, userId, messages.text("menu.welcome", player.getLocale(), player.getNombreCompleto()),
                    homeButtons(player));
            return true;
        }).orElse(false);
    }

    public boolean list(String key, long userId) {
        return player(userId).map(player -> {
            list(key, player, userId, 0);
            return true;
        }).orElse(false);
    }

    public boolean callback(Callback callback) {
        String data = Objects.requireNonNullElse(callback.data(), "");
        if (!properties.enabled() || !data.startsWith("m:")) {
            return false;
        }
        var actor = player(callback.from().id());
        var locale = actor.map(PlayerPadel::getLocale)
                .orElseGet(() -> PlayerTelegramOnboarding.language(callback.from().languageCode()));
        api.acknowledge(callback.id(), "");
        String key = "menu:" + callback.id();
        if (actor.isEmpty()) {
            send(key, callback.from().id(), messages.text("menu.connect", locale), List.of(List.of(
                    Button.link(messages.text("menu.connectButton", locale), baseUrl + "/telegram/join"))));
            return true;
        }
        try {
            handle(key, callback, actor.orElseThrow(), data.split(":", -1));
        } catch (AccountException | IllegalArgumentException | ResourceNotFoundException
                 | TournamentRegistrationException exception) {
            send(key + ":unavailable", callback.from().id(), messages.text("menu.unavailable", locale),
                    back(locale));
        }
        return true;
    }

    private void handle(String key, Callback callback, PlayerPadel player, String[] parts) {
        if (parts.length == 2 && parts[1].equals("home")) {
            home(key, callback.from().id());
        } else if (parts.length == 3 && parts[1].equals("events")) {
            list(key, player, callback.from().id(), Integer.parseInt(parts[2]));
        } else if (parts.length == 2 && parts[1].equals("receipts")) {
            String message = receiptRegistrations.choices(player.getId()).isEmpty()
                    ? "receipt.unavailable" : "receipt.help";
            send(key, callback.from().id(), messages.text(message, player.getLocale()), back(player.getLocale()));
        } else if (parts.length == 6) {
            action(key, callback, player, parts);
        } else {
            throw unavailable();
        }
    }

    private void action(String key, Callback callback, PlayerPadel player, String[] parts) {
        String session = connections.menuSession(callback.from().id()).orElseThrow(PlayerTelegramMenu::unavailable);
        if (!session.equals(parts[5])) {
            throw unavailable();
        }
        long registrationId = Long.parseLong(parts[2], 36);
        long version = Long.parseLong(parts[3], 36);
        long start = Long.parseLong(parts[4], 36);
        var entry = entries(player).stream().filter(row -> row.registrationId() == registrationId)
                .filter(row -> row.version() == version && row.event().startsAt().toEpochSecond() == start)
                .findFirst().orElseThrow(PlayerTelegramMenu::unavailable);
        switch (parts[1]) {
            case "v" -> card(key, player, callback.from().id(), entry, session);
            case "c" -> confirm(key, callback, player, entry);
            case "w" -> withdrawalPrompt(key, callback.from().id(), player, entry, session);
            case "x" -> withdraw(key, callback, player, entry);
            default -> throw unavailable();
        }
    }

    private List<Entry> entries(PlayerPadel player) {
        return events.overview(player).upcoming().stream()
                .filter(row -> access.allowsEvent(row.event().id())).toList();
    }

    private void list(String key, PlayerPadel player, long userId, int page) {
        var rows = entries(player);
        var locale = player.getLocale();
        if (rows.isEmpty()) {
            send(key, userId, messages.text("menu.empty", locale), back(locale));
            return;
        }
        int pages = (rows.size() + PAGE_SIZE - 1) / PAGE_SIZE;
        if (page < 0 || page >= pages) {
            throw unavailable();
        }
        String session = connections.menuSession(userId).orElseThrow(PlayerTelegramMenu::unavailable);
        var choices = rows.stream().skip((long) page * PAGE_SIZE).limit(PAGE_SIZE)
                .map(row -> List.of(Button.action(label(row, locale), data("v", row, session))));
        var navigation = IntStream.rangeClosed(Math.max(0, page - 1), Math.min(pages - 1, page + 1))
                .filter(index -> index != page).mapToObj(index -> Button.action(
                        messages.text(index < page ? "menu.previous" : "menu.next", locale), "m:events:" + index)).toList();
        var buttons = Stream.concat(choices, Stream.of(navigation, back(locale).get(0)))
                .filter(row -> !row.isEmpty()).toList();
        send(key, userId, messages.text("menu.eventsTitle", locale, page + 1, pages), buttons);
    }

    private String label(Entry entry, Locale locale) {
        String name = messages.eventName(entry.event().name(), locale);
        return entry.event().startsAt().format(DateTimeFormatter.ofPattern("dd/MM")) + " · "
                + name.substring(0, Math.min(name.length(), 48));
    }

    private void card(String key, PlayerPadel player, long userId, Entry entry, String session) {
        var locale = player.getLocale();
        String text = messages.text("menu.card", locale, messages.eventName(entry.event().name(), locale),
                entry.event().startsAt().format(DATE), Objects.requireNonNullElse(entry.event().clubName(), "—"),
                messages.text("menu.registration." + entry.registrationStatus(), locale),
                messages.text("menu.participation." + entry.participationStatus(), locale));
        send(key, userId, text, cardButtons(player, entry, session));
    }

    private List<List<Button>> cardButtons(PlayerPadel player, Entry entry, String session) {
        var locale = player.getLocale();
        var confirm = entry.participation().stream().filter(row -> !row.delegated())
                .filter(row -> row.availableActions().contains(Decision.CONFIRM))
                .map(row -> List.of(Button.action(messages.text("confirm", locale), data("c", entry, session))));
        var withdrawal = entry.availableActions().contains(Action.WITHDRAW)
                ? Stream.of(List.of(Button.action(messages.text("menu.withdraw", locale), data("w", entry, session))))
                : Stream.<List<Button>>empty();
        var pair = entry.availableActions().contains(Action.CANCEL_PAIR)
                ? Stream.of(List.of(Button.link(messages.text("menu.cancelPair", locale), baseUrl + "/players/dashboard")))
                : Stream.<List<Button>>empty();
        var upload = registrations.findById(entry.registrationId())
                .filter(row -> row.getPlayer().getId().equals(player.getId()))
                .map(row -> receipts.buttons(row, player.getId(), locale)).orElseGet(List::of);
        return Stream.of(confirm, withdrawal, pair, upload.stream(), Stream.of(
                        List.of(Button.link(messages.text("view", locale), baseUrl + "/torneo/" + entry.event().id())),
                        List.of(Button.action(messages.text("menu.events", locale), "m:events:0"))))
                .flatMap(stream -> stream).toList();
    }

    private void confirm(String key, Callback callback, PlayerPadel player, Entry entry) {
        var request = entry.participation().stream().filter(row -> !row.delegated())
                .filter(row -> row.availableActions().contains(Decision.CONFIRM)
                        || row.status() == ParticipationStatus.CONFIRMED)
                .findFirst().orElseThrow(PlayerTelegramMenu::unavailable);
        var review = participation.confirmTelegram(request.requestId(), player, entry.event().startsAt().toEpochSecond());
        if (review.outdated() || review.status() != ParticipationStatus.CONFIRMED) {
            throw unavailable();
        }
        send("menu-confirmed:" + request.requestId() + ":" + entry.event().startsAt().toEpochSecond(),
                callback.from().id(), messages.text("confirmationMessage", player.getLocale(),
                        messages.eventName(entry.event().name(), player.getLocale())), back(player.getLocale()));
        api.editKeyboard(callback.message().chat().id(), callback.message().messageId(), back(player.getLocale()));
    }

    private void withdrawalPrompt(String key, long userId, PlayerPadel player, Entry entry, String session) {
        if (!entry.availableActions().contains(Action.WITHDRAW)) {
            throw unavailable();
        }
        var locale = player.getLocale();
        String prompt = entry.mode() == Mode.PAIR ? "menu.withdrawPairPrompt" : "menu.withdrawPrompt";
        send(key, userId, messages.text(prompt, locale, messages.eventName(entry.event().name(), locale)), List.of(
                List.of(Button.action(messages.text("menu.withdrawYes", locale), data("x", entry, session))),
                List.of(Button.action(messages.text("menu.keep", locale), data("v", entry, session)))));
    }

    private void withdraw(String key, Callback callback, PlayerPadel player, Entry entry) {
        events.withdrawTelegram(player, entry.registrationId(), entry.version(), entry.event().startsAt().toEpochSecond());
        send("menu-withdrawn:" + player.getId() + ":" + entry.registrationId() + ":" + entry.version(),
                callback.from().id(), messages.text("menu.withdrawn", player.getLocale(),
                        messages.eventName(entry.event().name(), player.getLocale())), back(player.getLocale()));
        api.editKeyboard(callback.message().chat().id(), callback.message().messageId(), back(player.getLocale()));
    }

    private List<List<Button>> homeButtons(PlayerPadel player) {
        var locale = player.getLocale();
        var upload = receiptRegistrations.choices(player.getId()).isEmpty() ? Stream.<List<Button>>empty()
                : Stream.of(List.of(Button.action(messages.text("receipt.button", locale), "m:receipts")));
        return Stream.concat(Stream.of(List.of(Button.action(messages.text("menu.events", locale), "m:events:0"))),
                Stream.concat(upload, Stream.of(List.of(Button.link(messages.text("menu.account", locale),
                        baseUrl + "/players/dashboard"))))).toList();
    }

    private List<List<Button>> back(Locale locale) {
        return List.of(List.of(Button.action(messages.text("menu.events", locale), "m:events:0"),
                Button.action(messages.text("menu.home", locale), "m:home")));
    }

    private Optional<PlayerPadel> player(long userId) {
        return connections.byUser(userId).filter(connection -> connection.enabled() && connection.chatId() == userId)
                .flatMap(connection -> players.findById(connection.playerId()))
                .filter(PlayerPadel::isActivo).filter(player -> !player.isGuestAccount())
                .filter(player -> access.allowsPlayer(player.getId()) && properties.allows(player.getId()));
    }

    private static String data(String action, Entry entry, String session) {
        return "m:" + action + ":" + Long.toString(entry.registrationId(), 36) + ":"
                + Long.toString(entry.version(), 36) + ":" + Long.toString(entry.event().startsAt().toEpochSecond(), 36)
                + ":" + session;
    }

    private void send(String key, long userId, String text, List<List<Button>> buttons) {
        delivery.sendOnce(key, null, null, userId, text, buttons);
    }

    private static AccountException unavailable() {
        return new AccountException(HttpStatus.CONFLICT, "PLAYER_EVENT_ACTION_UNAVAILABLE");
    }
}
