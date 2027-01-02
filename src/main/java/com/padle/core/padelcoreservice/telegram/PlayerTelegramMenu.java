package com.padle.core.padelcoreservice.telegram;

import com.padle.core.padelcoreservice.league.LeagueTelegramEntry;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.telegram.TelegramPlayer;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.padelcoreservice.config.PlayerTelegramMenuProperties;
import com.padle.core.application.registration.PlayerEventOverview.ParticipationAction;
import com.padle.core.application.registration.PlayerEventOverview.Action;
import com.padle.core.application.registration.PlayerEventOverview.Entry;
import com.padle.core.application.registration.PlayerEventOverview.Mode;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.receipts.ReceiptRegistrations;
import com.padle.core.application.receipts.ReceiptData.RegistrationRef;
import com.padle.core.padelcoreservice.service.PlayerEventsService;
import com.padle.core.padelcoreservice.service.PairTermsService;
import com.padle.core.padelcoreservice.service.DoubleTournamentRegistrationService;
import com.padle.core.padelcoreservice.service.TournamentParticipationService;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.stream.Collectors;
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
    private final PlayerProfiles players;
    private final PlayerTelegramAccess access;
    private final PlayerEventsService events;
    private final TournamentParticipationService participation;
    private final PairTermsService pairTerms;
    private final DoubleTournamentRegistrationService doubleRegistrations;
    private final ReceiptRegistrations receiptRegistrations;
    private final PlayerTelegramReceipts receipts;
    private final PlayerTelegramMessages messages;
    private final PlayerTelegramDelivery delivery;
    private final PlayerTelegramApi api;
    private final PlayerTelegramMenuProperties properties;
    private final PlayerTelegramOrganizerContact organizerContact;
    private final PlayerTelegramBookings bookings;
    private final PlayerTelegramTariffs tariffs;
    private final PlayerTelegramEventPayments eventPayments;
    private final LeagueTelegramEntry leagueEntry;
    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    public boolean home(String key, long userId) {
        return player(userId).map(player -> {
            send(key, userId, messages.text(bookings.available(player.id()) ? "booking.welcome" : "menu.welcome",
                            player.locale(), player.name()),
                    homeButtons(player));
            return true;
        }).orElse(false);
    }

    public boolean contact(String key, long userId, String languageCode) {
        if (!properties.enabled() || userId <= 0) return false;
        var actor = player(userId);
        var locale = actor.map(TelegramPlayer::locale)
                .orElseGet(() -> PlayerTelegramOnboarding.language(languageCode));
        var url = organizerContact.url();
        String message = url.isPresent() ? "menu.contactIntro" : "menu.contactUnavailable";
        var navigation = actor.stream().flatMap(player -> back(locale).stream());
        var buttons = Stream.concat(contactButtons(locale, url), navigation).toList();
        send(key, userId, messages.text(message, locale), buttons);
        return true;
    }

    public boolean list(String key, long userId) {
        return player(userId).map(player -> {
            list(key, player, userId, 0);
            return true;
        }).orElse(false);
    }

    public boolean callback(Callback callback) {
        if (bookings.callback(callback)) return true;
        String data = Objects.requireNonNullElse(callback.data(), "");
        if (!properties.enabled() || !data.startsWith("m:")) {
            return false;
        }
        var actor = player(callback.from().id());
        var locale = actor.map(TelegramPlayer::locale)
                .orElseGet(() -> PlayerTelegramOnboarding.language(callback.from().languageCode()));
        api.acknowledge(callback.id(), "");
        String key = "menu:" + callback.id();
        if (actor.isEmpty()) {
            var connect = Stream.of(List.of(Button.link(messages.text("menu.connectButton", locale),
                    baseUrl + "/telegram/join")));
            send(key, callback.from().id(), messages.text("menu.connect", locale),
                    Stream.concat(connect, leagueEntry.buttons(locale)).toList());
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

    private void handle(String key, Callback callback, TelegramPlayer player, String[] parts) {
        if (parts.length == 2 && parts[1].equals("home")) {
            home(key, callback.from().id());
        } else if (parts.length == 3 && parts[1].equals("events")) {
            list(key, player, callback.from().id(), Integer.parseInt(parts[2]));
        } else if (parts.length == 2 && parts[1].equals("receipts")) {
            String message = receiptRegistrations.choices(player.id()).isEmpty()
                    ? "receipt.unavailable" : "receipt.help";
            send(key, callback.from().id(), messages.text(message, player.locale()), back(player.locale()));
        } else if (parts.length == 6) {
            action(key, callback, player, parts);
        } else {
            throw unavailable();
        }
    }

    private void action(String key, Callback callback, TelegramPlayer player, String[] parts) {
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
            case "p" -> payment(key, player, callback.from().id(), entry, session);
            case "c" -> confirm(key, callback, player, entry);
            case "d" -> declinePrompt(key, callback.from().id(), player, entry, session);
            case "n" -> decline(key, callback, player, entry);
            case "w" -> withdrawalPrompt(key, callback.from().id(), player, entry, session);
            case "x" -> withdraw(key, callback, player, entry);
            case "q" -> requestDeclinePrompt(key, callback, player, entry, session);
            case "y" -> requestDecline(key, callback, player, entry);
            case "k" -> {
                api.editKeyboard(callback.message().chat().id(), callback.message().messageId(), List.of());
                card(key, player, callback.from().id(), entry, session);
            }
            default -> throw unavailable();
        }
    }

    private List<Entry> entries(TelegramPlayer player) {
        var overview = events.overview(player.id());
        var receiptIds = receiptRegistrations.choices(player.id()).stream()
                .map(row -> row.id()).collect(Collectors.toSet());
        var recent = overview.history().stream()
                .filter(row -> row.registrationStatus() != RegistrationStatus.CANCELLED)
                .filter(row -> receiptIds.contains(row.registrationId()));
        return Stream.concat(overview.upcoming().stream(), recent)
                .filter(row -> access.allowsEvent(row.event().id()))
                .sorted(Comparator.comparing(row -> row.event().startsAt())).toList();
    }

    private void list(String key, TelegramPlayer player, long userId, int page) {
        var rows = entries(player);
        var locale = player.locale();
        if (rows.isEmpty()) {
            var navigation = Stream.concat(bookings.homeButtons(player.id(), locale).stream(), back(locale).stream()).toList();
            send(key, userId, messages.text(bookings.available(player.id()) ? "booking.emptyOwn" : "menu.empty", locale), navigation);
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

    private void card(String key, TelegramPlayer player, long userId, Entry entry, String session) {
        var locale = player.locale();
        String text = messages.text("menu.card", locale, messages.eventName(entry.event().name(), locale),
                entry.event().startsAt().format(DATE), Objects.requireNonNullElse(entry.event().clubName(), "—"),
                messages.text("menu.registration." + entry.registrationStatus(), locale),
                messages.text("menu.participation." + entry.participationStatus(), locale));
        text += tariffs.saved(entry.registrationId(), entry.version(), player.id(), locale)
                .map(price -> "\n\n" + price).orElse("");
        if (entry.mode() != Mode.INDIVIDUAL) {
            String partner = entry.replacementNeeded() ? messages.text("menu.replacementNeeded", locale)
                    : Objects.requireNonNullElse(entry.partnerName(), messages.text("menu.noPartner", locale));
            text += "\n" + messages.text("menu.partner", locale, partner);
            if (entry.mode() == Mode.PAIR && participationOpen(entry)) text += "\n\n" + messages.text("menu.pairHelp", locale);
        }
        if (entry.cancellationDeadlinePassed() && !canDecline(entry)
                && !entry.availableActions().contains(Action.WITHDRAW)
                && !entry.availableActions().contains(Action.CANCEL_PAIR)) {
            text += "\n\n" + messages.text("menu.cancellationClosed", locale);
        }
        if (!participationOpen(entry)) text += "\n\n" + messages.text("menu.receiptAfterStart", locale);
        send(key, userId, text, cardButtons(player, entry, session));
    }

    private boolean participationOpen(Entry entry) {
        return entry.event().startsAt().isAfter(OffsetDateTime.now())
                && entry.event().status() != TournamentStatus.FINALIZADO
                && entry.event().status() != TournamentStatus.CANCELADO;
    }

    private void payment(String key, TelegramPlayer player, long userId, Entry entry, String session) {
        var locale = player.locale();
        var view = eventPayments.view(entry, player.id(), locale).orElseThrow(PlayerTelegramMenu::unavailable);
        var reference = new RegistrationRef(entry.registrationId(), entry.version(), player.id(), entry.event().id());
        var upload = view.upload() ? receipts.buttons(reference, player.id(), locale) : List.<List<Button>>of();
        var navigation = List.of(List.of(Button.action(messages.text("menu.payment.back", locale), data("v", entry, session))),
                List.of(Button.action(messages.text("menu.events", locale), "m:events:0")));
        var buttons = Stream.of(upload.stream(), contactButtons(locale), navigation.stream()).flatMap(stream -> stream).toList();
        String text = view.text() + (upload.isEmpty() ? "" : "\n\n" + messages.text("booking.payment.receiptHelp", locale));
        send(key, userId, text, buttons);
    }

    private boolean hasPartner(TelegramPlayer player, Entry entry) {
        return entry.mode() == Mode.PAIR && pairTerms.hasActivePartner(entry.event().id(), player.id());
    }

    private boolean canDecline(Entry entry) {
        return participationOpen(entry) && entry.participation().stream().anyMatch(row -> !row.delegated()
                && row.availableActions().contains(ParticipationAction.DECLINE));
    }

    private List<List<Button>> cardButtons(TelegramPlayer player, Entry entry, String session) {
        var locale = player.locale();
        boolean partner = hasPartner(player, entry);
        var confirm = entry.participation().stream().filter(row -> participationOpen(entry) && !row.delegated())
                .filter(row -> row.availableActions().contains(ParticipationAction.CONFIRM))
                .map(row -> List.of(Button.action(messages.text("confirm", locale), data("c", entry, session))));
        var decline = canDecline(entry) ? Stream.of(List.of(partner
                ? Button.action(messages.text("cancel", locale), data("d", entry, session))
                : Button.link(messages.text("menu.declineSite", locale), accountUrl()))) : Stream.<List<Button>>empty();
        boolean canWithdraw = participationOpen(entry) && entry.availableActions().contains(Action.WITHDRAW) && !canDecline(entry)
                && (entry.mode() != Mode.PAIR || partner);
        var withdrawal = canWithdraw
                ? Stream.of(List.of(Button.action(messages.text("cancel", locale), data("w", entry, session))))
                : Stream.<List<Button>>empty();
        var pair = participationOpen(entry) && entry.availableActions().contains(Action.CANCEL_PAIR)
                ? Stream.of(List.of(Button.link(messages.text("menu.cancelPair", locale), accountUrl())))
                : Stream.<List<Button>>empty();
        var upload = receipts.confirmationButtons(entry.event().id(), player.id(), locale);
        var payment = eventPayments.view(entry, player.id(), locale).stream()
                .map(view -> List.of(Button.action(messages.text("menu.payment.button", locale), data("p", entry, session))));
        return Stream.of(confirm, decline, withdrawal, replacementButtons(player, entry, partner), pair, payment, upload.stream(),
                        contactButtons(locale),
                        Stream.of(List.of(Button.link(messages.text("view", locale), baseUrl + "/torneo/" + entry.event().id())),
                                List.of(Button.action(messages.text("menu.events", locale), "m:events:0"))))
                .flatMap(stream -> stream).toList();
    }

    private Stream<List<Button>> replacementButtons(TelegramPlayer player, Entry entry, boolean partner) {
        var locale = player.locale();
        if (entry.mode() == Mode.INDIVIDUAL || !participationOpen(entry)) return Stream.empty();
        var self = partner && entry.availableActions().contains(Action.CANCEL_PAIR)
                ? Stream.of(List.of(Button.link(messages.text("menu.replaceSelf", locale), accountUrl())))
                : Stream.<List<Button>>empty();
        var change = doubleRegistrations.canReplaceCurrentPartner(entry.event().id(), player.id())
                ? Stream.of(List.of(Button.link(messages.text("menu.replacePartner", locale), accountUrl())))
                : Stream.<List<Button>>empty();
        var add = !partner ? Stream.of(List.of(Button.link(messages.text("menu.addPartner", locale), accountUrl())))
                : Stream.<List<Button>>empty();
        return Stream.of(self, change, add).flatMap(stream -> stream);
    }

    private String accountUrl() {
        return baseUrl + "/players/dashboard";
    }

    private void declinePrompt(String key, long userId, TelegramPlayer player, Entry entry, String session) {
        if (!canDecline(entry) || !hasPartner(player, entry)) throw unavailable();
        send(key, userId, messages.text(withdrawalPromptKey(entry), player.locale(),
                messages.eventName(entry.event().name(), player.locale())), List.of(
                List.of(Button.action(messages.text("menu.declineYes", player.locale()), data("n", entry, session))),
                List.of(Button.action(messages.text("menu.keep", player.locale()), data("v", entry, session)))));
    }

    private void decline(String key, Callback callback, TelegramPlayer player, Entry entry) {
        var request = entry.participation().stream().filter(row -> !row.delegated())
                .filter(row -> row.availableActions().contains(ParticipationAction.DECLINE))
                .findFirst().orElseThrow(PlayerTelegramMenu::unavailable);
        participation.declineTelegram(request.requestId(), player.id(), entry.event().startsAt().toEpochSecond());
        withdrawn(key, callback, player, entry);
    }

    private String withdrawalPromptKey(Entry entry) {
        if (entry.mode() != Mode.PAIR) return "menu.withdrawPrompt";
        return entry.registrationStatus() == RegistrationStatus.WAITLIST
                ? "menu.withdrawReservePrompt" : "menu.withdrawPairPrompt";
    }

    private void confirm(String key, Callback callback, TelegramPlayer player, Entry entry) {
        var request = entry.participation().stream().filter(row -> !row.delegated())
                .filter(row -> row.availableActions().contains(ParticipationAction.CONFIRM)
                        || row.status() == ParticipationStatus.CONFIRMED)
                .findFirst().orElseThrow(PlayerTelegramMenu::unavailable);
        var review = participation.confirmTelegram(request.requestId(), player.id(), entry.event().startsAt().toEpochSecond());
        if (review.outdated() || review.status() != ParticipationStatus.CONFIRMED) {
            throw unavailable();
        }
        var buttons = receipts.confirmationActions(entry.event().id(), player.id(), player.locale());
        send("menu-confirmed:" + request.requestId() + ":" + entry.event().startsAt().toEpochSecond(),
                callback.from().id(), messages.text("confirmationMessage", player.locale(),
                        messages.eventName(entry.event().name(), player.locale())), buttons);
        api.editKeyboard(callback.message().chat().id(), callback.message().messageId(), back(player.locale()));
    }

    private void withdrawalPrompt(String key, long userId, TelegramPlayer player, Entry entry, String session) {
        if (!entry.availableActions().contains(Action.WITHDRAW)
                || entry.mode() == Mode.PAIR && !hasPartner(player, entry)) {
            throw unavailable();
        }
        var locale = player.locale();
        String prompt = withdrawalPromptKey(entry);
        send(key, userId, messages.text(prompt, locale, messages.eventName(entry.event().name(), locale)), List.of(
                List.of(Button.action(messages.text("menu.withdrawYes", locale), data("x", entry, session))),
                List.of(Button.action(messages.text("menu.keep", locale), data("v", entry, session)))));
    }

    private void withdraw(String key, Callback callback, TelegramPlayer player, Entry entry) {
        events.withdrawTelegram(player.id(), entry.registrationId(), entry.version(), entry.event().startsAt().toEpochSecond());
        withdrawn(key, callback, player, entry);
    }

    private void requestDeclinePrompt(String key, Callback callback, TelegramPlayer player, Entry entry, String session) {
        long userId = callback.from().id();
        var locale = player.locale();
        if (requiresPairSite(player, entry)) {
            pairCancellationSite(key, userId, locale);
            return;
        }
        if (!participationOpen(entry) || (!canDecline(entry) && !entry.availableActions().contains(Action.WITHDRAW))) {
            cancellationClosed(key, userId, locale);
            return;
        }
        var eventName = messages.eventName(entry.event().name(), locale);
        var date = entry.event().startsAt().format(DATE);
        var club = Objects.requireNonNullElse(entry.event().clubName(), "—");
        var confirm = Button.action(messages.text("menu.withdrawYes", locale), data("y", entry, session));
        var keep = Button.action(messages.text("menu.keep", locale), data("k", entry, session));
        if (entry.mode() == Mode.PAIR) {
            var text = messages.text(withdrawalPromptKey(entry), locale, eventName) + "\n"
                    + date + " · " + club + "\n\n" + messages.text("menu.pairDeclineHint", locale);
            var website = Button.link(messages.text("menu.cancelPair", locale), accountUrl());
            send(key, userId, text, List.of(List.of(confirm), List.of(website), List.of(keep)));
            return;
        }
        send(key, userId, messages.text("menu.requestDeclinePrompt", locale, eventName, date, club),
                List.of(List.of(confirm), List.of(keep)));
    }

    private void requestDecline(String key, Callback callback, TelegramPlayer player, Entry entry) {
        if (requiresPairSite(player, entry)) {
            pairCancellationSite(key, callback.from().id(), player.locale());
        } else if (canDecline(entry)) {
            decline(key, callback, player, entry);
        } else if (events.declineOwnTelegram(player.id(), entry.registrationId(), entry.version(), entry.event().startsAt().toEpochSecond())) {
            withdrawn(key, callback, player, entry);
        } else {
            cancellationClosed(key, callback.from().id(), player.locale());
        }
    }

    private boolean requiresPairSite(TelegramPlayer player, Entry entry) {
        return entry.mode() == Mode.PAIR && !hasPartner(player, entry);
    }

    private void pairCancellationSite(String key, long userId, Locale locale) {
        send(key, userId, messages.text("menu.lastPairCancellation", locale), List.of(
                List.of(Button.link(messages.text("menu.cancelPair", locale), accountUrl())),
                back(locale).get(0)));
    }

    private void cancellationClosed(String key, long userId, Locale locale) {
        var buttons = Stream.concat(contactButtons(locale), back(locale).stream()).toList();
        send(key, userId, messages.text("menu.cancellationClosed", locale), buttons);
    }

    private void withdrawn(String key, Callback callback, TelegramPlayer player, Entry entry) {
        var locale = player.locale();
        var messageKey = entry.mode() != Mode.PAIR ? "menu.withdrawn"
                : entry.registrationStatus() == RegistrationStatus.WAITLIST ? "menu.withdrawnReserve" : "menu.withdrawnPair";
        var text = messages.text(messageKey, locale, messages.eventName(entry.event().name(), locale));
        if (entry.mode() == Mode.PAIR) {
            text += "\n\n" + messages.text("menu.notifyPartnerAfterWithdrawal", locale);
        }
        send("menu-withdrawn:" + player.id() + ":" + entry.registrationId() + ":" + entry.version(),
                callback.from().id(), text, back(locale));
        api.editKeyboard(callback.message().chat().id(), callback.message().messageId(), back(player.locale()));
    }

    private List<List<Button>> homeButtons(TelegramPlayer player) {
        var locale = player.locale();
        var upload = receiptRegistrations.choices(player.id()).isEmpty() ? Stream.<List<Button>>empty()
                : Stream.of(List.of(Button.action(messages.text("receipt.button", locale), "m:receipts")));
        return Stream.of(bookings.homeButtons(player.id(), locale).stream(),
                        Stream.of(List.of(Button.action(messages.text("menu.events", locale), "m:events:0"))),
                        upload, Stream.of(List.of(Button.link(messages.text("menu.account", locale), accountUrl()))),
                        contactButtons(locale), leagueEntry.buttons(locale))
                .flatMap(stream -> stream).toList();
    }

    private Stream<List<Button>> contactButtons(Locale locale) {
        return contactButtons(locale, organizerContact.url());
    }

    private Stream<List<Button>> contactButtons(Locale locale, Optional<String> url) {
        return url.stream().map(value -> List.of(Button.link(messages.text("menu.contact", locale), value)));
    }

    private List<List<Button>> back(Locale locale) {
        return List.of(List.of(Button.action(messages.text("menu.events", locale), "m:events:0"),
                Button.action(messages.text("menu.home", locale), "m:home")));
    }

    private Optional<TelegramPlayer> player(long userId) {
        return connections.byUser(userId).filter(connection -> connection.enabled() && connection.chatId() == userId)
                .flatMap(connection -> players.findById(connection.playerId()))
                .filter(Profile::activo).filter(player -> !player.isGuestAccount())
                .filter(player -> access.allowsPlayer(player.id()) && properties.allows(player.id()))
                .map(TelegramPlayerAdapter::from);
    }

    private static String data(String action, Entry entry, String session) {
        return eventCallback(action, entry.registrationId(), entry.version(), entry.event().startsAt().toEpochSecond(), session);
    }

    static String eventCallback(String action, long registrationId, long version, long expectedStart, String session) {
        return "m:" + action + ":" + Long.toString(registrationId, 36) + ":" + Long.toString(version, 36)
                + ":" + Long.toString(expectedStart, 36) + ":" + session;
    }

    private void send(String key, long userId, String text, List<List<Button>> buttons) {
        delivery.sendOnce(key, null, null, userId, text, buttons);
    }

    private static AccountException unavailable() {
        return new AccountException(HttpStatus.CONFLICT, "PLAYER_EVENT_ACTION_UNAVAILABLE");
    }
}
