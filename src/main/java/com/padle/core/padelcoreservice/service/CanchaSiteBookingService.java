package com.padle.core.padelcoreservice.service;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.registration.CanchaBookingLifecycle;
import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;
import com.padle.core.application.registration.CanchaBookingPricing.Rejected;
import com.padle.core.application.registration.CanchaBookingStore;
import com.padle.core.application.registration.CanchaBookingStore.Cycle;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.config.CanchaSiteBookingProperties;
import com.padle.core.padelcoreservice.config.PlayerTelegramTariffProperties;
import com.padle.core.padelcoreservice.dto.CanchaSiteBooking.Confirmed;
import com.padle.core.padelcoreservice.dto.CanchaSiteBooking.Review;
import com.padle.core.padelcoreservice.dto.CanchaSiteBooking.SavedPrice;
import com.padle.core.padelcoreservice.dto.CanchaSiteBooking.View;
import com.padle.core.padelcoreservice.exception.CanchaSiteBookingException;
import com.padle.core.padelcoreservice.exception.CanchaSiteBookingException.Code;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CanchaSiteBookingService {
    private static final Set<String> TARIFFS = Set.of(CanchaBookingPricing.THREE_HOURS, CanchaBookingPricing.FIVE_HOURS);
    private static final Duration LIFETIME = Duration.ofMinutes(15);
    private final TournamentCardStore events;
    private final TournamentRegistrations registrations;
    private final PlayerProfiles players;
    private final CanchaBookingStore store;
    private final CanchaBookingLifecycle pricing;
    private final TournamentService tournaments;
    private final TournamentAccessService access;
    private final CanchaSiteBookingProperties properties;
    private final PlayerTelegramTariffProperties telegram;
    private final Cache<UUID, Draft> drafts = CacheBuilder.newBuilder().maximumSize(2048)
            .expireAfterWrite(15, TimeUnit.MINUTES).build();

    private record Stamp(long registrationId, long version) { }
    private record Capacity(int maximum, int confirmed, long active) { }
    private record Draft(long eventId, long playerId, Quote quote, Instant startsAt, Stamp stamp, Capacity capacity) { }

    public View read(long eventId, long playerId) {
        var event = event(eventId, false);
        var config = supported(event) ? store.configuration(eventId) : Optional.<CanchaBookingPricing.Configuration>empty();
        var now = Instant.now();
        var tariffs = config.stream().flatMap(value -> value.tariffs().stream().filter(row -> row.active() && TARIFFS.contains(row.code()))
                .map(row -> CanchaBookingPricing.calculate(value, row.code(), Channel.WEB,
                        CanchaRegistrationPrices.event(event).startsAt(), now, true))).toList();
        var own = playerId > 0 ? ownPrices(playerId).stream()
                .filter(row -> row.eventId() == eventId).toList() : List.<SavedPrice>of();
        return new View(config.isPresent(), properties.enabled() && config.isPresent(),
                telegram.familyHintFor(eventId) && tariffs.stream().anyMatch(row -> row.tariffCode().equals(CanchaBookingPricing.FIVE_HOURS)),
                tariffs, own);
    }

    public List<SavedPrice> ownPrices(long playerId) {
        var current = registrations.activeForPlayer(playerId).stream()
                .map(row -> new Stamp(row.id(), row.cancellationVersion())).collect(Collectors.toSet());
        return store.activeCyclesForPlayer(playerId).stream().filter(this::selected)
                .filter(row -> current.contains(new Stamp(row.registrationId(), row.version()))).map(this::saved).toList();
    }

    public List<SavedPrice> organizerPrices(long eventId, Owner actor) {
        access.assertCanManageTournament(actor, eventId);
        var current = registrations.roster(eventId).stream().filter(row -> Boolean.TRUE.equals(row.isActive()))
                .map(row -> new Stamp(row.id(), row.cancellationVersion())).collect(Collectors.toSet());
        return store.cycles(eventId).stream().filter(this::selected)
                .filter(row -> current.contains(new Stamp(row.registrationId(), row.version())))
                .map(this::saved).toList();
    }

    public Review review(long eventId, long playerId, String tariffCode) {
        var event = event(eventId, false);
        requireAvailable(event, playerId);
        if (!TARIFFS.contains(tariffCode) || store.configuration(eventId).isEmpty()) { throw unavailable(); }
        rejectActive(eventId, playerId);
        try {
            var quote = pricing.review(CanchaRegistrationPrices.event(event), tariffCode, Channel.WEB, playerId);
            var capacity = capacity(event);
            var token = UUID.randomUUID();
            var current = stamp(eventId, playerId);
            drafts.put(token, new Draft(eventId, playerId, quote, CanchaRegistrationPrices.event(event).startsAt(),
                    current, capacity));
            // Повторная запись использует ту же оценку места, что и общая регистрация.
            long occupied = current.registrationId() > 0 ? capacity.confirmed() : capacity.active();
            return new Review(token, quote.reviewedAt().plus(LIFETIME), quote.price(),
                    occupied < capacity.maximum() ? RegistrationStatus.CONFIRMED : RegistrationStatus.WAITLIST);
        } catch (Rejected rejected) {
            throw unavailable();
        }
    }

    @Transactional
    public Confirmed confirm(long eventId, long playerId, UUID token) {
        var draft = Optional.ofNullable(drafts.getIfPresent(token)).orElseThrow(this::changed);
        if (draft.eventId() != eventId || draft.playerId() != playerId
                || Instant.now().isAfter(draft.quote().reviewedAt().plus(LIFETIME))) { throw changed(); }
        var event = event(eventId, true);
        requireAvailable(event, playerId);
        if (!draft.startsAt().equals(CanchaRegistrationPrices.event(event).startsAt())
                || !draft.stamp().equals(stamp(eventId, playerId)) || !draft.capacity().equals(capacity(event))) { throw changed(); }
        rejectActive(eventId, playerId);
        var row = tournaments.registerPlayerWithPrice(eventId, playerId, draft.quote());
        var cycle = store.cycle(row.getId(), row.getCancellationVersion()).orElseThrow(this::changed);
        return new Confirmed(true, row.getStatus(), row.getPosition(), row.getWaitlistPosition(), saved(cycle));
    }

    private TournamentCard event(long id, boolean lock) {
        return (lock ? events.lock(id) : events.find(id)).filter(row -> Boolean.TRUE.equals(row.isActive()))
                .orElseThrow(() -> new ResourceNotFoundException("Tournament"));
    }

    private void requireAvailable(TournamentCard event, long playerId) {
        if (!properties.enabled() || !supported(event) || !Set.of(TournamentStatus.PUBLICADO, TournamentStatus.REGISTRO_ABIERTO)
                .contains(event.fields().estado()) || !Instant.now().isBefore(CanchaRegistrationPrices.event(event).startsAt())) {
            throw unavailable();
        }
        players.findById(playerId).filter(PlayerProfiles.Profile::activo)
                .orElseThrow(() -> new AccessDeniedException("Forbidden"));
    }

    private void rejectActive(long eventId, long playerId) {
        if (registrations.forPlayer(eventId, playerId).filter(row -> Boolean.TRUE.equals(row.isActive())).isPresent()) { throw changed(); }
    }

    private Stamp stamp(long eventId, long playerId) {
        return registrations.forPlayer(eventId, playerId).map(row -> new Stamp(row.id(), row.cancellationVersion()))
                .orElse(new Stamp(0, 0));
    }

    private Capacity capacity(TournamentCard event) {
        return new Capacity(event.fields().cupoMax(), registrations.confirmedCount(event.id()), registrations.activeCount(event.id()));
    }

    private boolean supported(TournamentCard event) {
        return event.fields().tipo() == TournamentType.CANCHA_ABIERTA && event.fields().modalidad() != Modalidad.DOBLES;
    }

    private boolean selected(Cycle cycle) { return TARIFFS.contains(cycle.price().tariffCode()) && cycle.cancelledAt() == null; }

    private SavedPrice saved(Cycle cycle) {
        return new SavedPrice(cycle.eventId(), cycle.registrationId(), cycle.version(), cycle.price(),
                cycle.fixedAt() == null && cycle.status() == RegistrationStatus.WAITLIST);
    }

    private CanchaSiteBookingException changed() { return new CanchaSiteBookingException(Code.CHANGED); }
    private CanchaSiteBookingException unavailable() { return new CanchaSiteBookingException(Code.UNAVAILABLE); }
}
