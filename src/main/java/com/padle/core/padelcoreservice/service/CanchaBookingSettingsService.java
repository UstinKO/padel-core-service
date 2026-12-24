package com.padle.core.padelcoreservice.service;

import com.padle.core.web.admin.AdminBookingSettings;

import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Configuration;
import com.padle.core.application.registration.CanchaBookingPricing.Offer;
import com.padle.core.application.registration.CanchaBookingPricing.Tariff;
import com.padle.core.application.registration.CanchaBookingStore;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.Publication;
import com.padle.core.padelcoreservice.config.CanchaSiteBookingProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramTariffProperties;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.Input;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.View;
import com.padle.core.padelcoreservice.exception.CanchaSettingsException;
import com.padle.core.padelcoreservice.exception.CanchaSettingsException.Code;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.calendar.EventSchedule;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CanchaBookingSettingsService implements AdminBookingSettings {
    private static final Set<String> CODES = Set.of(CanchaBookingPricing.THREE_HOURS, CanchaBookingPricing.FIVE_HOURS);
    private static final Set<Channel> CHANNELS = Set.of(Channel.TELEGRAM, Channel.WEB);
    private final CanchaBookingStore store;
    private final TournamentCardStore events;
    private final TournamentAccessService access;
    private final CanchaSiteBookingProperties web;
    private final PlayerTelegramTariffProperties telegram;

    public View read(long eventId, Owner actor) {
        var event = event(eventId, actor, false);
        return store.settings(eventId).map(row -> view(event, input(event, row), row, true)).orElseGet(() -> {
            var preset = defaults(event);
            return view(event, preset, configuration(event, preset), false);
        });
    }

    public View preview(long eventId, Input input, Owner actor) {
        var event = event(eventId, actor, false);
        requireCurrent(event, input);
        return view(event, input, false);
    }

    @Transactional
    public View save(long eventId, Input input, Owner actor) {
        var event = event(eventId, actor, true);
        requireCurrent(event, input);
        store.saveDraft(eventId, input.revision(), configuration(event, input), actor.getId(), Instant.now());
        return read(eventId, actor);
    }

    @Transactional
    public View publish(long eventId, Publication input, Owner actor) {
        var event = event(eventId, actor, true);
        var draft = store.settings(eventId).orElseThrow(() -> new CanchaSettingsException(Code.CONFLICT));
        if (input.revision() != draft.revision() || !startsAt(event).equals(input.startsAt())
                || !EventSchedule.zone(event.fields().timeZone()).getId().equals(input.timeZone())) {
            throw new CanchaSettingsException(Code.CONFLICT);
        }
        if (!canPublish()) { throw new CanchaSettingsException(Code.INVALID); }
        var published = new Configuration(draft.revision() + 1, draft.tariffs(), draft.offer());
        store.configure(eventId, draft.revision(), published, actor.getId(), Instant.now());
        return read(eventId, actor);
    }

    private boolean canPublish() {
        return web.enabled() && telegram.enabled() && !telegram.pilotEnabled();
    }

    /** Вызывается внутри создания копии, чтобы событие и черновик фиксировались вместе. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void copy(long sourceId, long targetId, Owner actor) {
        event(sourceId, actor, false);
        var target = events.find(targetId).orElseThrow(() -> new ResourceNotFoundException("Tournament"));
        access.assertCanManageTournament(actor, targetId);
        if (!supported(target)) { return; }
        store.settings(sourceId).ifPresent(configuration -> {
            var old = configuration.offer();
            var offer = old.endsAt() == null ? old : new Offer(false, old.percentage(), 48, null,
                    old.channels(), old.tariffCodes());
            var copied = new Configuration(1, configuration.tariffs(), offer);
            store.saveDraft(targetId, 0, copied, actor.getId(), Instant.now());
        });
    }

    public void assertCopySource(long sourceId, Owner actor) { event(sourceId, actor, false); }

    private TournamentCard event(long id, Owner actor, boolean lock) {
        if (actor == null || actor.isAdminRole()) { throw new AccessDeniedException("Forbidden"); }
        access.assertCanManageTournament(actor, id);
        var event = (lock ? events.lock(id) : events.find(id))
                .orElseThrow(() -> new ResourceNotFoundException("Tournament"));
        if (!access.canManage(actor, event.ownerId(), event.fields().clubId())) {
            throw new AccessDeniedException("Forbidden");
        }
        if (!supported(event)) { throw new CanchaSettingsException(Code.UNSUPPORTED); }
        return event;
    }

    private boolean supported(TournamentCard event) {
        return event.fields().tipo() == TournamentType.CANCHA_ABIERTA && event.fields().modalidad() != Modalidad.DOBLES;
    }

    private void requireCurrent(TournamentCard event, Input input) {
        long revision = store.settings(event.id()).map(Configuration::revision).orElse(0L);
        if (revision != input.revision() || !startsAt(event).equals(input.startsAt())
                || !EventSchedule.zone(event.fields().timeZone()).getId().equals(input.timeZone())) {
            throw new CanchaSettingsException(Code.CONFLICT);
        }
        if (!configuration(event, input).offer().deadline(startsAt(event)).isBefore(startsAt(event))) {
            throw new CanchaSettingsException(Code.INVALID);
        }
    }

    private Configuration configuration(TournamentCard event, Input input) {
        try {
            if (input.tariffs().size() != 2 || !input.tariffs().stream().map(CanchaBookingSettings.Tariff::code)
                    .collect(java.util.stream.Collectors.toSet()).equals(CODES)
                    || input.tariffs().stream().noneMatch(CanchaBookingSettings.Tariff::active)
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
        var zone = EventSchedule.zone(event.fields().timeZone());
        if (zone.getRules().getValidOffsets(local).size() != 1) { throw new CanchaSettingsException(Code.INVALID); }
        return local.atZone(zone).toInstant();
    }

    private Input defaults(TournamentCard event) {
        return new Input(0, startsAt(event), EventSchedule.zone(event.fields().timeZone()).getId(), tariffs(CanchaBookingPricing.standardTariffs()),
                offer(event, Offer.disabled()));
    }

    private Input input(TournamentCard event, Configuration value) {
        return new Input(value.revision(), startsAt(event), EventSchedule.zone(event.fields().timeZone()).getId(), tariffs(value.tariffs()), offer(event, value.offer()));
    }

    private List<CanchaBookingSettings.Tariff> tariffs(List<Tariff> values) {
        return values.stream().map(row -> new CanchaBookingSettings.Tariff(row.code(), row.amount(), row.active())).toList();
    }

    private CanchaBookingSettings.Offer offer(TournamentCard event, Offer offer) {
        var local = offer.endsAt() == null ? null : LocalDateTime.ofInstant(offer.endsAt(), EventSchedule.zone(event.fields().timeZone()));
        return new CanchaBookingSettings.Offer(offer.enabled(), offer.percentage(), offer.hoursBefore(), local,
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
        return new View(event.id(), event.fields().nombre(), EventSchedule.zone(event.fields().timeZone()).getId(), saved,
                store.configuration(event.id()).map(Configuration::revision).orElse(0L), input,
                config.offer().deadline(startsAt(event)), now, prices, webPrices, saved && canPublish());
    }

    private Instant startsAt(TournamentCard event) { return CanchaRegistrationPrices.event(event).startsAt(); }
}
