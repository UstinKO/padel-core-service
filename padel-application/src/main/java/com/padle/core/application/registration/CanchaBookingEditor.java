package com.padle.core.application.registration;

import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Configuration;
import com.padle.core.application.registration.CanchaBookingPricing.Offer;
import com.padle.core.application.registration.CanchaBookingPricing.Price;
import com.padle.core.application.registration.CanchaBookingPricing.Tariff;
import com.padle.core.application.registration.CanchaSettingsException.Code;
import com.padle.core.application.tournament.EventTiming;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentType;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CanchaBookingEditor {
    public interface Manager {
        long id();
        void requireSettings();
        void requireAccess(long eventId);
        void requireAccess(TournamentCard event);
    }

    public record TariffInput(String code, BigDecimal amount, boolean active) { }
    public record OfferInput(boolean enabled, BigDecimal percentage, Integer hoursBefore, LocalDateTime endsAtLocal,
                             Set<Channel> channels, Set<String> tariffCodes) { }
    public record Input(long revision, Instant startsAt, String timeZone, List<TariffInput> tariffs, OfferInput offer) { }
    public record Publication(long revision, Instant startsAt, String timeZone) { }
    public record View(long eventId, String eventName, String timeZone, boolean saved, long publishedRevision,
                       Input input, Instant deadline, Instant calculatedAt, List<Price> prices, List<Price> webPrices,
                       boolean publishAvailable) { }

    private static final Set<String> CODES = Set.of(CanchaBookingPricing.THREE_HOURS, CanchaBookingPricing.FIVE_HOURS);
    private static final Set<Channel> CHANNELS = Set.of(Channel.TELEGRAM, Channel.WEB);
    private final CanchaBookingStore store;
    private final TournamentCardStore events;
    private final boolean publicationEnabled;

    public View read(long eventId, Manager actor) {
        var event = event(eventId, actor, false);
        return store.settings(eventId).map(row -> view(event, input(event, row), row, true)).orElseGet(() -> {
            var preset = defaults(event);
            return view(event, preset, configuration(event, preset), false);
        });
    }

    public View preview(long eventId, Input input, Manager actor) {
        var event = event(eventId, actor, false);
        requireCurrent(event, input);
        return view(event, input, false);
    }

    @Transactional
    public View save(long eventId, Input input, Manager actor) {
        var event = event(eventId, actor, true);
        requireCurrent(event, input);
        store.saveDraft(eventId, input.revision(), configuration(event, input), actor.id(), Instant.now());
        return read(eventId, actor);
    }

    @Transactional
    public View publish(long eventId, Publication input, Manager actor) {
        var event = event(eventId, actor, true);
        var draft = store.settings(eventId).orElseThrow(() -> new CanchaSettingsException(Code.CONFLICT));
        if (input.revision() != draft.revision() || !startsAt(event).equals(input.startsAt())
                || !EventTiming.zone(event.fields().timeZone()).getId().equals(input.timeZone())) {
            throw new CanchaSettingsException(Code.CONFLICT);
        }
        if (!publicationEnabled) { throw new CanchaSettingsException(Code.INVALID); }
        var published = new Configuration(draft.revision() + 1, draft.tariffs(), draft.offer());
        store.configure(eventId, draft.revision(), published, actor.id(), Instant.now());
        return read(eventId, actor);
    }

    /** Вызывается внутри создания копии, чтобы событие и черновик фиксировались вместе. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void copy(long sourceId, long targetId, Manager actor) {
        event(sourceId, actor, false);
        var target = events.find(targetId).orElseThrow(() -> new IndividualEnrollment.Missing("Tournament"));
        actor.requireAccess(targetId);
        if (!supported(target)) { return; }
        store.settings(sourceId).ifPresent(configuration -> {
            var old = configuration.offer();
            var offer = old.endsAt() == null ? old : new Offer(false, old.percentage(), 48, null,
                    old.channels(), old.tariffCodes());
            var copied = new Configuration(1, configuration.tariffs(), offer);
            store.saveDraft(targetId, 0, copied, actor.id(), Instant.now());
        });
    }

    public void assertCopySource(long sourceId, Manager actor) { event(sourceId, actor, false); }

    private TournamentCard event(long id, Manager actor, boolean lock) {
        actor.requireSettings();
        actor.requireAccess(id);
        var event = (lock ? events.lock(id) : events.find(id))
                .orElseThrow(() -> new IndividualEnrollment.Missing("Tournament"));
        actor.requireAccess(event);
        if (!supported(event)) { throw new CanchaSettingsException(Code.UNSUPPORTED); }
        return event;
    }

    private boolean supported(TournamentCard event) {
        return event.fields().tipo() == TournamentType.CANCHA_ABIERTA && event.fields().modalidad() != Modalidad.DOBLES;
    }

    private void requireCurrent(TournamentCard event, Input input) {
        long revision = store.settings(event.id()).map(Configuration::revision).orElse(0L);
        if (revision != input.revision() || !startsAt(event).equals(input.startsAt())
                || !EventTiming.zone(event.fields().timeZone()).getId().equals(input.timeZone())) {
            throw new CanchaSettingsException(Code.CONFLICT);
        }
        if (!configuration(event, input).offer().deadline(startsAt(event)).isBefore(startsAt(event))) {
            throw new CanchaSettingsException(Code.INVALID);
        }
    }

    private Configuration configuration(TournamentCard event, Input input) {
        try {
            if (input.tariffs().size() != 2 || !input.tariffs().stream().map(TariffInput::code)
                    .collect(java.util.stream.Collectors.toSet()).equals(CODES)
                    || input.tariffs().stream().noneMatch(TariffInput::active)
                    || !CHANNELS.containsAll(input.offer().channels())
                    || input.offer().enabled() && input.tariffs().stream().noneMatch(row -> row.active()
                    && input.offer().tariffCodes().contains(row.code()))) {
                throw new CanchaSettingsException(Code.INVALID);
            }
            var tariffs = input.tariffs().stream().map(row -> new Tariff(row.code(),
                    row.code().equals(CanchaBookingPricing.THREE_HOURS) ? 180 : 300, row.amount(), "ARS", row.active())).toList();
            var proposal = input.offer();
            var offer = new Offer(proposal.enabled(), proposal.percentage(), proposal.hoursBefore(),
                    absolute(event, proposal.endsAtLocal()), proposal.channels(), proposal.tariffCodes());
            return new Configuration(input.revision() + 1, tariffs, offer);
        } catch (IllegalArgumentException | ArithmeticException exception) {
            throw new CanchaSettingsException(Code.INVALID);
        }
    }

    private Instant absolute(TournamentCard event, LocalDateTime local) {
        if (local == null) { return null; }
        var zone = EventTiming.zone(event.fields().timeZone());
        if (zone.getRules().getValidOffsets(local).size() != 1) { throw new CanchaSettingsException(Code.INVALID); }
        return local.atZone(zone).toInstant();
    }

    private Input defaults(TournamentCard event) {
        return new Input(0, startsAt(event), EventTiming.zone(event.fields().timeZone()).getId(), tariffs(CanchaBookingPricing.standardTariffs()),
                offer(event, Offer.disabled()));
    }

    private Input input(TournamentCard event, Configuration value) {
        return new Input(value.revision(), startsAt(event), EventTiming.zone(event.fields().timeZone()).getId(), tariffs(value.tariffs()), offer(event, value.offer()));
    }

    private List<TariffInput> tariffs(List<Tariff> values) {
        return values.stream().map(row -> new TariffInput(row.code(), row.amount(), row.active())).toList();
    }

    private OfferInput offer(TournamentCard event, Offer offer) {
        var local = offer.endsAt() == null ? null : LocalDateTime.ofInstant(offer.endsAt(), EventTiming.zone(event.fields().timeZone()));
        return new OfferInput(offer.enabled(), offer.percentage(), offer.hoursBefore(), local,
                offer.channels(), offer.tariffCodes());
    }

    private View view(TournamentCard event, Input input, boolean saved) {
        return view(event, input, configuration(event, input), saved);
    }

    private View view(TournamentCard event, Input input, Configuration config, boolean saved) {
        var now = Instant.now();
        var prices = config.tariffs().stream().filter(Tariff::active).map(row -> CanchaBookingPricing.calculate(
                config, row.code(), Channel.TELEGRAM, startsAt(event), now, true)).toList();
        var webPrices = config.tariffs().stream().filter(Tariff::active).map(row -> CanchaBookingPricing.calculate(
                config, row.code(), Channel.WEB, startsAt(event), now, true)).toList();
        return new View(event.id(), event.fields().nombre(), EventTiming.zone(event.fields().timeZone()).getId(), saved,
                store.configuration(event.id()).map(Configuration::revision).orElse(0L), input,
                config.offer().deadline(startsAt(event)), now, prices, webPrices, saved && publicationEnabled);
    }

    private Instant startsAt(TournamentCard event) { return CanchaRegistrationCharges.event(event).startsAt(); }
}
