package com.padle.core.application.community;

import static com.padle.core.application.community.AsadoException.Code.*;
import com.padle.core.application.community.AsadoModels.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.transaction.annotation.Transactional;

@Transactional(readOnly = true)
public class AsadoService {
    private static final Pattern TELEGRAM = Pattern.compile("[A-Za-z][A-Za-z0-9_]{4,31}");
    private final AsadoStore store;
    private final Settings settings;

    public AsadoService(AsadoStore store, Settings settings) {
        this.store = store;
        this.settings = settings;
    }

    public Settings settings() { return settings; }

    public Overview overview(long playerId) {
        return new Overview(settings, store.find(settings.tournamentId(), playerId));
    }

    @Transactional
    public Signup save(long playerId, Input input) {
        if (!settings.registrationOpen()) throw new AsadoException(REGISTRATION_CLOSED);
        var telegram = normalizeTelegram(input.telegram());
        var portions = portions(input);
        if (input.paymentMethod() == null) throw new AsadoException(PAYMENT_METHOD_REQUIRED);
        if (input.version() < 0) throw new AsadoException(VERSION_CONFLICT);
        store.lockPlayer(playerId);
        var previous = store.find(settings.tournamentId(), playerId);
        if (previous.filter(s -> s.active() && s.people() == portions.total() && s.standardPortions() == portions.standard()
                && s.telegram().equals(telegram) && s.paymentMethod() == input.paymentMethod()).isPresent()) {
            return previous.orElseThrow();
        }
        requireVersion(previous, input.version());
        var signup = new Signup(settings.tournamentId(), playerId, "", telegram, portions.total(), input.paymentMethod(),
                previous.map(Signup::unitPrice).orElse(settings.unitPrice()),
                previous.map(Signup::amountPaid).orElse(BigDecimal.ZERO), true, input.version() + 1, Instant.now(),
                portions.standard(), previous.map(Signup::standardUnitPrice).orElse(settings.standardUnitPrice()));
        if (signup.total().setScale(2).precision() > 14) throw new AsadoException(PEOPLE_REQUIRED);
        return store.save(signup, previous.filter(Signup::active).isPresent() ? Action.UPDATE : Action.REGISTER, playerId, false);
    }

    @Transactional
    public Signup cancel(long playerId, long version) {
        store.lockPlayer(playerId);
        var previous = requireSignup(playerId);
        if (!previous.active()) return previous;
        requireVersion(Optional.of(previous), version);
        return store.save(copy(previous, previous.amountPaid(), false), Action.CANCEL, playerId, false);
    }

    @Transactional
    public Signup payment(long playerId, BigDecimal amount, long version, long organizerId) {
        if (amount == null || amount.signum() < 0 || amount.scale() > 2 || amount.precision() > 14) {
            throw new AsadoException(INVALID_PAYMENT);
        }
        store.lockPlayer(playerId);
        var previous = requireSignup(playerId);
        requireVersion(Optional.of(previous), version);
        if (amount.compareTo(previous.amountPaid()) == 0) return previous;
        return store.save(copy(previous, amount, previous.active()), Action.PAYMENT, organizerId, true);
    }

    public Register register() {
        var signups = store.list(settings.tournamentId());
        return new Register(signups, new Totals(signups.stream().filter(Signup::active).mapToLong(Signup::people).sum(),
                sum(signups, Signup::total), sum(signups, Signup::amountPaid),
                sum(signups, Signup::outstanding), sum(signups, Signup::overpaid),
                signups.stream().filter(Signup::active).mapToLong(Signup::smallPortions).sum(),
                signups.stream().filter(Signup::active).mapToLong(Signup::standardPortions).sum(),
                signups.stream().filter(Signup::active).mapToLong(Signup::meatGrams).sum()));
    }

    public static String normalizeTelegram(String raw) {
        var username = Objects.requireNonNullElse(raw, "").strip();
        if (username.startsWith("https://t.me/")) username = username.substring(13);
        else if (username.startsWith("t.me/")) username = username.substring(5);
        else if (username.startsWith("@")) username = username.substring(1);
        if (!TELEGRAM.matcher(username).matches()) throw new AsadoException(TELEGRAM_REQUIRED);
        return "@" + username.toLowerCase(Locale.ROOT);
    }

    private record Portions(int total, int standard) {}

    private static Portions portions(Input input) {
        if (input.smallPortions() == null && input.standardPortions() == null) {
            if (input.people() == null || input.people() < 1) throw new AsadoException(PEOPLE_REQUIRED);
            return new Portions(input.people(), 0);
        }
        int small = Objects.requireNonNullElse(input.smallPortions(), 0);
        int standard = Objects.requireNonNullElse(input.standardPortions(), 0);
        long total = (long) small + standard;
        if (small < 0 || standard < 0 || total < 1 || total > Integer.MAX_VALUE
                || (input.people() != null && input.people().longValue() != total)) {
            throw new AsadoException(PEOPLE_REQUIRED);
        }
        return new Portions((int) total, standard);
    }

    private Signup requireSignup(long playerId) {
        return store.find(settings.tournamentId(), playerId).orElseThrow(() -> new AsadoException(SIGNUP_NOT_FOUND));
    }

    private static Signup copy(Signup s, BigDecimal paid, boolean active) {
        return new Signup(s.tournamentId(), s.playerId(), s.name(), s.telegram(), s.people(), s.paymentMethod(),
                s.unitPrice(), paid, active, s.version() + 1, Instant.now(), s.standardPortions(), s.standardUnitPrice());
    }

    private static void requireVersion(Optional<Signup> previous, long version) {
        if (previous.map(Signup::version).orElse(0L) != version) throw new AsadoException(VERSION_CONFLICT);
    }

    private static BigDecimal sum(List<Signup> signups, java.util.function.Function<Signup, BigDecimal> amount) {
        return signups.stream().map(amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
