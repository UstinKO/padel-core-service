package com.padle.core.integrations.telegram;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.receipts.ReceiptData.RegistrationRef;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Reason;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Step;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramPaymentInstructions;
import com.padle.core.application.telegram.PlayerTelegramTariffs;
import com.padle.core.application.telegram.TelegramBooking;
import com.padle.core.application.telegram.TelegramBooking.Category;
import com.padle.core.application.telegram.TelegramText;
import com.padle.core.application.tournament.EventTiming;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.PublicTournamentCatalog.Event;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.springframework.dao.DataAccessException;

public class PlayerTelegramBookings {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm 'UTC'xxx");
    private final TelegramBooking service;
    private final PlayerTelegramTariffs tariffs;
    private final PlayerTelegramPaymentInstructions paymentInstructions;
    private final TelegramReceiptButtons receipts;
    private final LongPredicate enabled;
    private final TelegramText messages;
    private final PlayerTelegramDelivery delivery;
    private final PlayerTelegramApi api;
    private final PlayerTelegramBookingTracking tracking;
    private final String baseUrl;
    private final Predicate<RuntimeException> expectedFailure;
    private final Predicate<RuntimeException> refreshFailure;

    public PlayerTelegramBookings(TelegramBooking service, PlayerTelegramTariffs tariffs,
            PlayerTelegramPaymentInstructions paymentInstructions, TelegramReceiptButtons receipts,
            LongPredicate enabled, TelegramText messages, PlayerTelegramDelivery delivery,
            PlayerTelegramApi api, PlayerTelegramBookingTracking tracking, String baseUrl,
            Predicate<RuntimeException> expectedFailure, Predicate<RuntimeException> refreshFailure) {
        this.service = service;
        this.tariffs = tariffs;
        this.paymentInstructions = paymentInstructions;
        this.receipts = receipts;
        this.enabled = enabled;
        this.messages = messages;
        this.delivery = delivery;
        this.api = api;
        this.tracking = tracking;
        this.baseUrl = baseUrl;
        this.expectedFailure = expectedFailure;
        this.refreshFailure = refreshFailure;
    }

    public boolean available(long playerId) {
        return enabled.test(playerId);
    }

    public List<List<Button>> homeButtons(long playerId, Locale locale) {
        return available(playerId) ? List.of(List.of(button("booking.open", locale, "b:home"))) : List.of();
    }

    public boolean callback(Callback callback) {
        String data = Objects.requireNonNullElse(callback.data(), "");
        if (!data.startsWith("b:")) return false;
        api.acknowledge(callback.id(), "");
        var actor = service.actor(callback.from().id());
        var locale = actor.map(Profile::locale)
                .orElseGet(() -> service.locale(callback.from().id(), callback.from().languageCode()));
        String key = "booking:" + callback.id();
        if (actor.isEmpty() || callback.message().chat().id() != callback.from().id()
                || !"private".equals(callback.message().chat().type())) {
            send(key, callback.from().id(), messages.text("booking.unavailable", locale), back(locale));
            return true;
        }
        try {
            handle(key, callback, locale, data.split(":", -1), actor.orElseThrow().id());
        } catch (RuntimeException exception) {
            if (!(exception instanceof TelegramBooking.Unavailable || exception instanceof IllegalArgumentException)
                    && !expectedFailure.test(exception)) throw exception;
            if (exception instanceof TelegramBooking.Rejected rejected) {
                tracking.observe(key, actor.orElseThrow().id(), Step.OUTCOME, rejected.reason());
            } else if (!(exception instanceof IllegalArgumentException)
                    && (data.startsWith("b:v:") || data.startsWith("b:r:") || data.startsWith("b:q:"))) {
                tracking.observe(key, actor.orElseThrow().id(), Step.OUTCOME, Reason.EVENT_UNAVAILABLE);
            }
            if (data.startsWith("b:q:") && refreshTariffs(key, callback, locale, data)) return true;
            send(key + ":unavailable", callback.from().id(), messages.text("booking.unavailable", locale), back(locale));
        }
        return true;
    }

    private void handle(String key, Callback callback, Locale locale, String[] parts, long playerId) {
        long userId = callback.from().id();
        if (parts.length == 2 && parts[1].equals("home")) {
            tracking.observe(key, playerId, Step.CATALOG, Reason.NONE);
            catalog(key, userId, locale);
        } else if (parts.length == 2 && parts[1].equals("tournaments")) {
            formats(key, userId, locale);
        } else if (parts.length == 4 && parts[1].equals("l")) {
            list(key, userId, locale, Category.valueOf(parts[2]), Integer.parseInt(parts[3]));
        } else if (parts.length == 3 && parts[1].equals("v")) {
            long eventId = Long.parseLong(parts[2], 36);
            if (eventId <= 0) throw new IllegalArgumentException("Неверное мероприятие");
            tracking.observe(key, playerId, Step.EVENT, Reason.NONE);
            card(key, userId, eventId, "", true);
        } else if (parts.length == 4 && parts[1].equals("p")) {
            pricedCard(key, userId, Long.parseLong(parts[2], 36), parts[3]);
        } else if (parts.length == 6 && parts[1].equals("q")) {
            registerTariff(key, callback, locale, parts, playerId);
        } else if (parts.length == 5 && parts[1].equals("r")) {
            register(key, callback, locale, parts, playerId);
        } else {
            throw new IllegalArgumentException("Недопустимое действие каталога");
        }
    }

    private void catalog(String key, long userId, Locale locale) {
        send(key, userId, messages.text("booking.choose", locale), List.of(
                List.of(button("booking.CANCHA", locale, "b:l:CANCHA:0")),
                List.of(button("booking.TRAINING", locale, "b:l:TRAINING:0")),
                List.of(button("booking.tournaments", locale, "b:tournaments")),
                List.of(button("menu.home", locale, "m:home"))));
    }

    private void formats(String key, long userId, Locale locale) {
        send(key, userId, messages.text("booking.chooseFormat", locale), List.of(
                List.of(button("booking.INDIVIDUAL", locale, "b:l:INDIVIDUAL:0")),
                List.of(button("booking.PAIRS", locale, "b:l:PAIRS:0")),
                List.of(button("booking.back", locale, "b:home"))));
    }

    private void list(String key, long userId, Locale locale, Category category, int page) {
        var result = service.page(userId, category, page);
        var choices = result.events().stream().map(row -> List.of(Button.action(label(row, locale),
                "b:v:" + Long.toString(row.id(), 36))));
        var pages = IntStream.rangeClosed(Math.max(0, page - 1), Math.min(result.pages() - 1, page + 1))
                .filter(index -> index != page).mapToObj(index -> button(index < page ? "menu.previous" : "menu.next",
                        locale, "b:l:" + category + ":" + index)).toList();
        String title = result.events().isEmpty() ? messages.text("booking.empty", locale)
                : messages.text("booking.list", locale, messages.text("booking." + category, locale), page + 1, result.pages());
        if (category == Category.PAIRS) title += "\n\n" + messages.text("booking.pairHelp", locale);
        var navigation = List.of(button("booking.back", locale,
                category == Category.INDIVIDUAL || category == Category.PAIRS ? "b:tournaments" : "b:home"));
        send(key, userId, title, Stream.concat(choices, Stream.of(pages, navigation))
                .filter(row -> !row.isEmpty()).toList());
    }

    private String label(Event event, Locale locale) {
        String name = messages.eventName(event.nombre(), locale);
        return event.fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM")) + " " + event.horaInicio()
                + " · " + name.substring(0, Math.min(name.length(), 42));
    }

    private void card(String key, long userId, long eventId, String prefix, boolean observe) {
        var review = service.review(userId, eventId);
        Reason reason = TelegramBooking.reason(review);
        if (observe && reason != Reason.NONE) {
            tracking.observe(key, review.player().id(), Step.OUTCOME, reason);
        }
        var locale = review.player().locale();
        var event = review.event();
        var choices = service.tariffChoices(review);
        String body = prefix + description(event, locale, tariffs.configured(event, review.player().id()));
        var actions = choices.isEmpty() ? registrationButtons(review, locale) : choices.stream()
                .map(choice -> List.of(Button.action(tariffs.label(choice.quote().price(), locale) + " — "
                        + tariffs.amount(choice.quote().price()), "b:p:" + Long.toString(eventId, 36) + ":" + choice.selector())))
                .toList();
        body += tariffs.offerSummary(event, review.player().id(), choices, locale);
        if (!choices.isEmpty()) body += "\n\n" + messages.text("booking.tariff.choose", locale)
                + tariffs.familyHint(event, choices, locale);
        if (Category.PAIRS.matches(event)) {
            body += "\n\n" + messages.text("booking.pairHelp", locale);
        } else if (review.existing()) {
            body += "\n\n" + messages.text("booking.already", locale)
                    + service.savedTariff(review).map(price -> "\n\n" + price).orElse("");
        } else {
            body += "\n\n" + messages.text(review.waitlist() ? "booking.full" : "booking.places", locale,
                    Math.max(0, event.available()));
            if (!review.problemKey().isEmpty()) body += "\n\n" + messages.text(review.problemKey(), locale);
        }
        var navigation = List.of(List.of(Button.link(messages.text("view", locale), eventUrl(event))),
                List.of(button("booking.open", locale, "b:home"), button("menu.home", locale, "m:home")));
        delivery.sendOnce(key, null, null, userId, body, Stream.concat(actions.stream(), navigation.stream()).toList(),
                tariffs.offerEntities(body, event, review.player().id(), choices, locale));
    }

    private List<List<Button>> registrationButtons(TelegramBooking.Review review, Locale locale) {
        if (Category.PAIRS.matches(review.event())) {
            return List.of(List.of(Button.link(messages.text("booking.onSite", locale), eventUrl(review.event()))));
        }
        if (review.existing()) return List.of(List.of(button("menu.events", locale, "m:events:0")));
        if (!review.problemKey().isEmpty()) {
            return List.of(List.of(Button.link(messages.text("menu.account", locale), baseUrl + "/players/dashboard")));
        }
        return List.of(List.of(button(review.waitlist() ? "booking.joinReserve" : "booking.register", locale, review.actionData())));
    }

    private String description(Event event, Locale locale) {
        return description(event, locale, false);
    }

    private String description(Event event, Locale locale, boolean choosingTariff) {
        var start = EventTiming.start(event.fechaInicio(), event.horaInicio(), event.timeZone());
        String category = category(event, locale);
        if (Category.PAIRS.matches(event)) {
            return messages.text("booking.pairCard", locale, messages.eventName(event.nombre(), locale), start.format(DATE),
                    Objects.requireNonNullElse(event.details().clubNombre(), "—"), category,
                    event.precio() == null ? "—" : event.precio().stripTrailingZeros().toPlainString(),
                    Objects.requireNonNullElse(event.moneda(), "ARS"));
        }
        String deadline = event.deadlineCancelacion() == null
                ? start.minusHours(24).format(DATE) : event.deadlineCancelacion().atZone(start.getZone()).format(DATE);
        return messages.text(choosingTariff ? "booking.tariff.card" : "booking.card", locale, messages.eventName(event.nombre(), locale), start.format(DATE),
                Objects.requireNonNullElse(event.details().clubNombre(), "—"), category,
                event.precio() == null ? "—" : event.precio().stripTrailingZeros().toPlainString(),
                Objects.requireNonNullElse(event.moneda(), "ARS"), deadline);
    }

    private String category(Event event, Locale locale) {
        if (event.categoriaNivel() == null) return "—";
        var level = Nivel.valueOf(event.categoriaNivel());
        return messages.eventName(level == Nivel.TODOS || Nivel.isPlayerLevel(level)
                ? level.name() : level.getDisplay(), locale);
    }

    private void register(String key, Callback callback, Locale locale, String[] parts, long playerId) {
        long eventId = Long.parseLong(parts[2], 36);
        long issued = Long.parseLong(parts[3], 36);
        if (eventId <= 0 || issued < 0 || parts[4].isBlank()) throw new IllegalArgumentException("Неверная запись");
        tracking.observe(key, playerId, Step.ATTEMPT, Reason.NONE);
        TelegramBooking.Result result;
        try {
            result = service.register(callback.from().id(), eventId, issued, parts[4]);
        } catch (DataAccessException exception) {
            tracking.observe(key, playerId, Step.OUTCOME, Reason.TECHNICAL_ERROR);
            throw exception;
        }
        if (result.outcome() == TelegramBooking.Outcome.CHANGED) {
            tracking.observe(key, playerId, Step.OUTCOME, Reason.CARD_CHANGED);
            card(key, callback.from().id(), eventId, messages.text("booking.changed", locale) + "\n\n", false);
            return;
        }
        if (result.outcome() == TelegramBooking.Outcome.EXISTING) {
            tracking.observe(key, playerId, Step.OUTCOME, Reason.ALREADY_REGISTERED);
        }
        String state = result.outcome() == TelegramBooking.Outcome.EXISTING ? "booking.already"
                : result.status() == RegistrationStatus.WAITLIST ? "booking.reserved" : "booking.registered";
        String body = messages.text(state, locale, result.waitlistPosition()) + "\n\n"
                + description(result.event(), locale) + "\n\n" + messages.text("booking.resultHelp", locale);
        send(key, callback.from().id(), body, back(locale));
        api.editKeyboard(callback.message().chat().id(), callback.message().messageId(), back(locale));
    }

    private void pricedCard(String key, long userId, long eventId, String selector) {
        var priced = service.pricedReview(userId, eventId, selector);
        var review = priced.registration();
        if (review.existing() || !review.problemKey().isEmpty()) {
            card(key, userId, eventId, "", false);
            return;
        }
        var locale = review.player().locale();
        String body = description(review.event(), locale, true) + "\n\n"
                + tariffs.reviewSummary(review.event(), review.player().id(), priced.choice(), review.waitlist(), locale) + "\n\n"
                + messages.text(review.waitlist() ? "booking.tariff.reserveHelp" : "booking.tariff.review", locale);
        delivery.sendOnce(key, null, null, userId, body, List.of(
                List.of(Button.action(messages.text(review.waitlist() ? "booking.joinReserve" : "booking.tariff.register",
                        locale, tariffs.amount(priced.choice().quote().price())), priced.actionData())),
                List.of(button("booking.tariff.change", locale, "b:v:" + Long.toString(eventId, 36))),
                List.of(Button.link(messages.text("view", locale), eventUrl(review.event())))),
                tariffs.offerEntities(body, review.event(), review.player().id(), List.of(priced.choice()), locale));
    }

    private void registerTariff(String key, Callback callback, Locale locale, String[] parts, long playerId) {
        long eventId = Long.parseLong(parts[2], 36);
        long issued = Long.parseLong(parts[4], 36);
        if (eventId <= 0 || issued < 0 || parts[5].isBlank()) throw new IllegalArgumentException("Неверная запись");
        tracking.observe(key, playerId, Step.ATTEMPT, Reason.NONE);
        TelegramBooking.PricedResult priced;
        try {
            priced = service.registerTariff(callback.from().id(), eventId, parts[3], issued, parts[5]);
        } catch (DataAccessException exception) {
            tracking.observe(key, playerId, Step.OUTCOME, Reason.TECHNICAL_ERROR);
            throw exception;
        }
        var result = priced.result();
        if (result.outcome() == TelegramBooking.Outcome.CHANGED) {
            tracking.observe(key, playerId, Step.OUTCOME, Reason.CARD_CHANGED);
            card(key, callback.from().id(), eventId, messages.text("booking.changed", locale) + "\n\n", false);
            return;
        }
        if (result.outcome() == TelegramBooking.Outcome.EXISTING) {
            tracking.observe(key, playerId, Step.OUTCOME, Reason.ALREADY_REGISTERED);
        }
        String state = result.outcome() == TelegramBooking.Outcome.EXISTING ? "booking.already"
                : result.status() == RegistrationStatus.WAITLIST ? "booking.reserved" : "booking.registered";
        String body = messages.text(state, locale, result.waitlistPosition()) + "\n\n"
                + description(result.event(), locale, true) + "\n\n"
                + tariffs.saved(priced.registrationId(), priced.version(), playerId, locale).orElse("") + "\n\n"
                + messages.text("booking.resultHelp", locale);
        var instructions = paymentInstructions.afterBooking(priced, playerId, locale);
        var upload = instructions.isPresent() ? receipts.buttons(new RegistrationRef(priced.registrationId(),
                priced.version(), playerId, result.event().id()), playerId, locale) : List.<List<Button>>of();
        body += instructions.map(text -> "\n\n" + text).orElse("");
        if (!upload.isEmpty()) body += "\n\n" + messages.text("booking.payment.receiptHelp", locale);
        var buttons = Stream.concat(upload.stream(), back(locale).stream()).toList();
        send(key, callback.from().id(), body, buttons);
        api.editKeyboard(callback.message().chat().id(), callback.message().messageId(), back(locale));
    }

    private boolean refreshTariffs(String key, Callback callback, Locale locale, String data) {
        try {
            long eventId = Long.parseLong(data.split(":", -1)[2], 36);
            card(key + ":updated", callback.from().id(), eventId, messages.text("booking.changed", locale) + "\n\n", false);
            return true;
        } catch (RuntimeException exception) {
            if (!(exception instanceof TelegramBooking.Unavailable || exception instanceof IllegalArgumentException)
                    && !refreshFailure.test(exception)) throw exception;
            return false;
        }
    }

    private String eventUrl(Event event) {
        return baseUrl + "/torneo/" + event.id();
    }

    private List<List<Button>> back(Locale locale) {
        return List.of(List.of(button("menu.events", locale, "m:events:0")),
                List.of(button("booking.open", locale, "b:home"), button("menu.home", locale, "m:home")));
    }

    private Button button(String key, Locale locale, String data) {
        return Button.action(messages.text(key, locale), data);
    }

    private void send(String key, long userId, String text, List<List<Button>> buttons) {
        delivery.sendOnce(key, null, null, userId, text, buttons);
    }
}
