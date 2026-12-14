package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramBookingStatistics;
import com.padle.core.application.telegram.PlayerTelegramBookingJourney.Reason;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.PublicTournamentCatalog;
import com.padle.core.application.tournament.PublicTournamentCatalog.Event;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentVisibility;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.config.PlayerTelegramBookingProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramMenuProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.service.TournamentLevelPolicy;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.padelcoreservice.service.calendar.EventSchedule;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayerTelegramBookingService {
    private final PlayerTelegramBookingStatistics statistics;
    private final PlayerTelegramTariffs tariffs;
    private static final long QUOTE_SECONDS = 15 * 60;
    private final PublicTournamentCatalog catalog;
    private final TournamentCardStore tournaments;
    private final TournamentRegistrations registrations;
    private final TournamentService tournamentService;
    private final PlayerProfiles players;
    private final PlayerTelegramStore connections;
    private final PlayerTelegramAccess access;
    private final PlayerTelegramMenuProperties menu;
    private final PlayerTelegramBookingProperties properties;
    private final PlayerTelegramProperties telegram;

    public enum Category {
        CANCHA, TRAINING, INDIVIDUAL, PAIRS;

        boolean matches(Event event) {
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

    public static final class Rejected extends AccountException {
        private final Reason reason;

        private Rejected(Reason reason) {
            super(HttpStatus.CONFLICT, "TELEGRAM_BOOKING_UNAVAILABLE");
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
        return linkedPlayer(userId).filter(player -> access.allowsPlayer(player.id()) && menu.allows(player.id())
                && properties.allows(player.id()));
    }

    public Locale locale(long userId, String languageCode) {
        return linkedPlayer(userId).map(Profile::locale)
                .orElseGet(() -> PlayerTelegramOnboarding.language(languageCode));
    }

    private Optional<Profile> linkedPlayer(long userId) {
        return connections.byUser(userId)
                .filter(row -> row.enabled() && row.chatId() == userId && row.userId() == userId)
                .flatMap(row -> players.findById(row.playerId()))
                .filter(Profile::activo).filter(player -> !player.isGuestAccount());
    }

    @Timed(name = "telegram.booking.catalog.time", tags = {"operation=catalog"})
    public Page page(long userId, Category category, int page) {
        actor(userId).orElseThrow(PlayerTelegramBookingService::unavailable);
        var rows = listed().stream().filter(category::matches).toList();
        int pages = Math.max(1, (rows.size() + 4) / 5);
        if (page < 0 || page >= pages) throw unavailable();
        return new Page(rows.stream().skip((long) page * 5).limit(5).toList(), page, pages);
    }

    public Review review(long userId, long eventId) {
        return review(userId, eventId, Instant.now().getEpochSecond());
    }

    private Review review(long userId, long eventId, long issued) {
        var player = actor(userId).orElseThrow(PlayerTelegramBookingService::unavailable);
        var event = listed().stream().filter(row -> row.id() == eventId).findFirst()
                .orElseThrow(() -> unavailableEvent(eventId));
        var previous = registrations.forPlayer(eventId, player.id());
        boolean existing = previous.filter(row -> Boolean.TRUE.equals(row.isActive())).isPresent();
        String stamp = previous.map(row -> row.id() + ":" + row.cancellationVersion() + ":"
                + row.status() + ":" + row.isActive() + ":" + row.registrationDate()).orElse("new");
        String session = connections.menuSession(userId).orElseThrow(PlayerTelegramBookingService::unavailable);
        long occupied = previous.isPresent() ? registrations.confirmedCount(eventId) : registrations.activeCount(eventId);
        String token = signature(userId + ":" + player.id() + ":" + session + ":" + issued + ":" + event + ":" + stamp + ":" + occupied);
        String data = "b:r:" + Long.toString(eventId, 36) + ":" + Long.toString(issued, 36) + ":" + token;
        return new Review(player, event, existing, occupied >= Objects.requireNonNullElse(event.cupoMax(), 0),
                problem(event, player), data);
    }

    @Timed(name = "telegram.booking.register.time", tags = {"operation=register"})
    @Transactional
    public Result register(long userId, long eventId, long issued, String signature) {
        connections.guardConnections();
        var player = actor(userId).orElseThrow(PlayerTelegramBookingService::unavailable);
        tournaments.lock(eventId).orElseThrow(PlayerTelegramBookingService::unavailable);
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
        var saved = tournamentService.registerPlayerFromTelegram(eventId, player.id());
        statistics.created(new PlayerTelegramBookingStatistics.Created(saved.getId(),
                saved.getCancellationVersion(), player.id(), saved.getStatus()));
        return new Result(Outcome.CREATED, current.event(), saved.getStatus(), saved.getWaitlistPosition());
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
        String token = signature(review.actionData() + ":" + choice.quote());
        String data = "b:q:" + Long.toString(eventId, 36) + ":" + selector + ":"
                + Long.toString(issued, 36) + ":" + token;
        return new PricedReview(review, choice, data);
    }

    @Transactional
    public PricedResult registerTariff(long userId, long eventId, String selector, long issued, String token) {
        connections.guardConnections();
        var player = actor(userId).orElseThrow(PlayerTelegramBookingService::unavailable);
        tournaments.lock(eventId).orElseThrow(PlayerTelegramBookingService::unavailable);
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
        var saved = tournamentService.registerPlayerFromTelegramWithPrice(eventId, player.id(), priced.choice().quote());
        statistics.created(new PlayerTelegramBookingStatistics.Created(saved.getId(), saved.getCancellationVersion(),
                player.id(), saved.getStatus()));
        return new PricedResult(new Result(Outcome.CREATED, current.event(), saved.getStatus(), saved.getWaitlistPosition()),
                saved.getId(), saved.getCancellationVersion());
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
        var today = LocalDate.now(EventSchedule.zone(null)).minusDays(1);
        var now = Instant.now();
        return catalog.calendar(today, null).stream().filter(Event::registrationOpen)
                .filter(row -> access.allowsEvent(row.id()))
                .filter(row -> EventSchedule.start(row.fechaInicio(), row.horaInicio(), row.timeZone()).toInstant().isAfter(now))
                .toList();
    }

    private String problem(Event event, Profile player) {
        if (Category.PAIRS.matches(event)) return "booking.pairHelp";
        if (!player.hasValidContact()) return "booking.contactRequired";
        var category = Optional.ofNullable(event.categoriaNivel()).map(Nivel::valueOf).orElse(Nivel.SIN_ESPECIFICAR);
        var verdict = TournamentLevelPolicy.evaluate(event.tipo(), category, player.nivelJugador()).verdict();
        if (verdict != TournamentLevelPolicy.Verdict.ALLOWED) return "booking.levelRequired";
        if (tariffs.configured(event, player.id()) && tariffs.choices(event, player.id(), Instant.now().getEpochSecond()).isEmpty()) {
            return "booking.tariff.unavailable";
        }
        return event.cupoMax() == null || event.cupoMax() <= 0 ? "booking.unavailable" : "";
    }

    private String signature(String value) {
        if (telegram.botToken().isBlank()) throw unavailable();
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(telegram.botToken().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            var digest = mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(digest, 16));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Не удалось подписать действие записи", exception);
        }
    }

    private static AccountException unavailable() {
        return new AccountException(HttpStatus.CONFLICT, "TELEGRAM_BOOKING_UNAVAILABLE");
    }

    private Rejected unavailableEvent(long eventId) {
        Reason reason = tournaments.find(eventId).filter(row -> Boolean.TRUE.equals(row.isActive())
                        && row.fields().visibilidad() != TournamentVisibility.SOLO_POR_ENLACE
                        && access.allowsEvent(row.id()))
                .map(row -> {
                    var fields = row.fields();
                    if (!EventSchedule.start(fields.fechaInicio(), fields.horaInicio(), fields.timeZone())
                            .toInstant().isAfter(Instant.now())) return Reason.EVENT_STARTED;
                    return fields.estado() != TournamentStatus.REGISTRO_ABIERTO
                            ? Reason.REGISTRATION_CLOSED : Reason.EVENT_UNAVAILABLE;
                }).orElse(Reason.EVENT_UNAVAILABLE);
        return new Rejected(reason);
    }
}
