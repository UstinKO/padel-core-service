package com.padle.core.application.telegram;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Reason;
import com.padle.core.application.tournament.EventTiming;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.PublicTournamentCatalog;
import com.padle.core.application.tournament.PublicTournamentCatalog.Event;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.tournament.TournamentVisibility;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.LongPredicate;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TelegramBooking {
    private final PlayerTelegramBookingStatistics statistics;
    private final PlayerTelegramTariffs tariffs;
    private static final long QUOTE_SECONDS = 15 * 60;
    private final PublicTournamentCatalog catalog;
    private final TournamentCardStore tournaments;
    private final TournamentRegistrations registrations;
    public record Saved(long id, long version, RegistrationStatus status, Integer waitlistPosition) {}

    public interface Registration {
        boolean levelAllowed(TournamentType type, Nivel category, Nivel playerLevel);
        Saved register(long eventId, long playerId);
        Saved register(long eventId, long playerId, CanchaBookingPricing.Quote quote);
    }

    private final Registration registration;
    private final PlayerProfiles players;
    private final PlayerTelegramConnections connections;
    private final PlayerTelegramAccess access;
    private final LongPredicate bookingEnabled;
    private final Function<String, String> signer;

    public enum Category {
        CANCHA, TRAINING, INDIVIDUAL, PAIRS;

        public boolean matches(Event event) {
            boolean pair = event.modalidad() == Modalidad.DOBLES || event.tipo() == TournamentType.AMERICANO_TEAMS;
            return switch (this) {
                case PAIRS -> pair;
                case CANCHA -> !pair && event.tipo() == TournamentType.CANCHA_ABIERTA;
                case TRAINING -> !pair && event.tipo() == TournamentType.PADEL_CLINIC;
                case INDIVIDUAL -> !pair && event.tipo() != TournamentType.CANCHA_ABIERTA
                        && event.tipo() != TournamentType.PADEL_CLINIC;
            };
        }
    }

    public record Page(List<Event> events, int page, int pages) {}
    public record Review(Profile player, Event event, boolean existing, boolean waitlist,
                         String problemKey, String actionData) {}
    public record PricedReview(Review registration, PlayerTelegramTariffs.Choice choice, String actionData) { }
    public record PricedResult(Result result, long registrationId, long version) { }
    public enum Outcome { CREATED, EXISTING, CHANGED }
    public record Result(Outcome outcome, Event event, RegistrationStatus status, Integer waitlistPosition) {}

    public static class Unavailable extends RuntimeException {
        public Unavailable() {
            super("TELEGRAM_BOOKING_UNAVAILABLE");
        }
    }

    public static final class Rejected extends Unavailable {
        private final Reason reason;

        private Rejected(Reason reason) {
            this.reason = reason;
        }

        public Reason reason() { return reason; }
    }

    public static Reason reason(Review review) {
        if (Category.PAIRS.matches(review.event())) return Reason.PAIRS_ON_SITE;
        if (review.existing()) return Reason.ALREADY_REGISTERED;
        return switch (review.problemKey()) {
            case "booking.contactRequired" -> Reason.CONTACT_REQUIRED;
            case "booking.levelRequired" -> Reason.LEVEL_REQUIRED;
            case "" -> Reason.NONE;
            default -> Reason.EVENT_UNAVAILABLE;
        };
    }

    public Optional<Profile> actor(long userId) {
        return linkedPlayer(userId).filter(player -> access.allowsPlayer(player.id()) && bookingEnabled.test(player.id()));
    }

    public Locale locale(long userId, String languageCode) {
        return linkedPlayer(userId).map(Profile::locale)
                .orElseGet(() -> TelegramLocale.forLanguage(languageCode));
    }

    private Optional<Profile> linkedPlayer(long userId) {
        return connections.byUser(userId)
                .filter(row -> row.enabled() && row.chatId() == userId && row.userId() == userId)
                .flatMap(row -> players.findById(row.playerId()))
                .filter(Profile::activo).filter(player -> !player.isGuestAccount());
    }

    public Page page(long userId, Category category, int page) {
        actor(userId).orElseThrow(TelegramBooking::unavailable);
        var rows = listed().stream().filter(category::matches).toList();
        int pages = Math.max(1, (rows.size() + 4) / 5);
        if (page < 0 || page >= pages) throw unavailable();
        return new Page(rows.stream().skip((long) page * 5).limit(5).toList(), page, pages);
    }

    public Review review(long userId, long eventId) {
        return review(userId, eventId, Instant.now().getEpochSecond());
    }

    private Review review(long userId, long eventId, long issued) {
        var player = actor(userId).orElseThrow(TelegramBooking::unavailable);
        var event = listed().stream().filter(row -> row.id() == eventId).findFirst()
                .orElseThrow(() -> unavailableEvent(eventId));
        var previous = registrations.forPlayer(eventId, player.id());
        boolean existing = previous.filter(row -> Boolean.TRUE.equals(row.isActive())).isPresent();
        String stamp = previous.map(row -> row.id() + ":" + row.cancellationVersion() + ":"
                + row.status() + ":" + row.isActive() + ":" + row.registrationDate()).orElse("new");
        String session = connections.generation(userId).map(TelegramMenuSession::id).orElseThrow(TelegramBooking::unavailable);
        long occupied = previous.isPresent() ? registrations.confirmedCount(eventId) : registrations.activeCount(eventId);
        String token = signer.apply(userId + ":" + player.id() + ":" + session + ":" + issued + ":" + event + ":" + stamp + ":" + occupied);
        String data = "b:r:" + Long.toString(eventId, 36) + ":" + Long.toString(issued, 36) + ":" + token;
        return new Review(player, event, existing, occupied >= Objects.requireNonNullElse(event.cupoMax(), 0),
                problem(event, player), data);
    }

    @Transactional
    public Result register(long userId, long eventId, long issued, String signature) {
        connections.guardConnections();
        var player = actor(userId).orElseThrow(TelegramBooking::unavailable);
        tournaments.lock(eventId).orElseThrow(TelegramBooking::unavailable);
        var current = review(userId, eventId, issued);
        var previous = registrations.forPlayer(eventId, player.id());
        var existing = previous.filter(row -> Boolean.TRUE.equals(row.isActive()));
        if (existing.isPresent()) {
            var row = existing.orElseThrow();
            return new Result(Outcome.EXISTING, current.event(), row.status(), row.waitlistPosition());
        }
        long age = Instant.now().getEpochSecond() - issued;
        String expected = current.actionData().substring(current.actionData().lastIndexOf(':') + 1);
        if (age < 0 || age > QUOTE_SECONDS || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8))) {
            return new Result(Outcome.CHANGED, current.event(), RegistrationStatus.CANCELLED, null);
        }
        if (!current.problemKey().isEmpty()) throw new Rejected(reason(current));
        var saved = registration.register(eventId, player.id());
        statistics.created(new PlayerTelegramBookingStatistics.Created(saved.id(),
                saved.version(), player.id(), saved.status()));
        return new Result(Outcome.CREATED, current.event(), saved.status(), saved.waitlistPosition());
    }

    public List<PlayerTelegramTariffs.Choice> tariffChoices(Review review) {
        if (review.existing() || !review.problemKey().isEmpty()) return List.of();
        return tariffs.choices(review.event(), review.player().id(), Instant.now().getEpochSecond());
    }

    public Optional<String> savedTariff(Review review) {
        if (!review.existing()) return Optional.empty();
        return registrations.forPlayer(review.event().id(), review.player().id())
                .filter(row -> Boolean.TRUE.equals(row.isActive()))
                .flatMap(row -> tariffs.saved(row.id(), row.cancellationVersion(), review.player().id(), review.player().locale()));
    }

    public PricedReview pricedReview(long userId, long eventId, String selector) {
        return pricedReview(userId, eventId, selector, Instant.now().getEpochSecond());
    }

    private PricedReview pricedReview(long userId, long eventId, String selector, long issued) {
        var review = review(userId, eventId, issued);
        var choice = tariffs.choice(review.event(), review.player().id(), selector, issued);
        String token = signer.apply(review.actionData() + ":" + choice.quote());
        String data = "b:q:" + Long.toString(eventId, 36) + ":" + selector + ":"
                + Long.toString(issued, 36) + ":" + token;
        return new PricedReview(review, choice, data);
    }

    @Transactional
    public PricedResult registerTariff(long userId, long eventId, String selector, long issued, String token) {
        connections.guardConnections();
        var player = actor(userId).orElseThrow(TelegramBooking::unavailable);
        tournaments.lock(eventId).orElseThrow(TelegramBooking::unavailable);
        var current = review(userId, eventId, issued);
        var existing = registrations.forPlayer(eventId, player.id()).filter(row -> Boolean.TRUE.equals(row.isActive()));
        if (existing.isPresent()) {
            var row = existing.orElseThrow();
            return new PricedResult(new Result(Outcome.EXISTING, current.event(), row.status(), row.waitlistPosition()),
                    row.id(), row.cancellationVersion());
        }
        long age = Instant.now().getEpochSecond() - issued;
        if (age < 0 || age > QUOTE_SECONDS) return changed(current.event());
        var priced = pricedReview(userId, eventId, selector, issued);
        if (!matchesCurrentQuote(priced, token)) return changed(current.event());
        if (!current.problemKey().isEmpty()) throw new Rejected(reason(current));
        var saved = registration.register(eventId, player.id(), priced.choice().quote());
        statistics.created(new PlayerTelegramBookingStatistics.Created(saved.id(), saved.version(),
                player.id(), saved.status()));
        return new PricedResult(new Result(Outcome.CREATED, current.event(), saved.status(), saved.waitlistPosition()),
                saved.id(), saved.version());
    }

    private boolean matchesCurrentQuote(PricedReview priced, String token) {
        String expected = priced.actionData().substring(priced.actionData().lastIndexOf(':') + 1);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
            return false;
        }
        var now = Instant.now();
        var review = priced.registration();
        var latest = tariffs.choice(review.event(), review.player().id(), priced.choice().selector(),
                now.getEpochSecond()).quote();
        try {
            priced.choice().quote().requireCurrent(latest.price(), now);
            return true;
        } catch (CanchaBookingPricing.Rejected rejected) {
            return false;
        }
    }

    private PricedResult changed(Event event) {
        return new PricedResult(new Result(Outcome.CHANGED, event, RegistrationStatus.CANCELLED, null), 0, 0);
    }

    private List<Event> listed() {
        var today = LocalDate.now(EventTiming.zone(null)).minusDays(1);
        var now = Instant.now();
        return catalog.calendar(today, null).stream().filter(Event::registrationOpen)
                .filter(row -> access.allowsEvent(row.id()))
                .filter(row -> EventTiming.start(row.fechaInicio(), row.horaInicio(), row.timeZone()).toInstant().isAfter(now))
                .toList();
    }

    private String problem(Event event, Profile player) {
        if (Category.PAIRS.matches(event)) return "booking.pairHelp";
        if (!player.hasValidContact()) return "booking.contactRequired";
        var category = Optional.ofNullable(event.categoriaNivel()).map(Nivel::valueOf).orElse(Nivel.SIN_ESPECIFICAR);
        if (!registration.levelAllowed(event.tipo(), category, player.nivelJugador())) return "booking.levelRequired";
        if (tariffs.configured(event, player.id()) && tariffs.choices(event, player.id(), Instant.now().getEpochSecond()).isEmpty()) {
            return "booking.tariff.unavailable";
        }
        return event.cupoMax() == null || event.cupoMax() <= 0 ? "booking.unavailable" : "";
    }

    private static Unavailable unavailable() {
        return new Unavailable();
    }

    private Rejected unavailableEvent(long eventId) {
        Reason reason = tournaments.find(eventId).filter(row -> Boolean.TRUE.equals(row.isActive())
                        && row.fields().visibilidad() != TournamentVisibility.SOLO_POR_ENLACE
                        && access.allowsEvent(row.id()))
                .map(row -> {
                    var fields = row.fields();
                    if (!EventTiming.start(fields.fechaInicio(), fields.horaInicio(), fields.timeZone())
                            .toInstant().isAfter(Instant.now())) return Reason.EVENT_STARTED;
                    return fields.estado() != TournamentStatus.REGISTRO_ABIERTO
                            ? Reason.REGISTRATION_CLOSED : Reason.EVENT_UNAVAILABLE;
                }).orElse(Reason.EVENT_UNAVAILABLE);
        return new Rejected(reason);
    }
}
