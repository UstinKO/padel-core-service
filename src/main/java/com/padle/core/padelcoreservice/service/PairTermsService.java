package com.padle.core.padelcoreservice.service;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistration.Terms;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.PairSettlements;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.Payments;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PairTermsService {
    private static final ZoneId EVENT_ZONE = ZoneId.of("America/Argentina/Buenos_Aires");

    private final TournamentCardStore tournaments;
    private final PairRegistrations registrations;
    private final Payments payments;
    private final PairSettlements ledger;
    private final TournamentNotificationService notifications;

    @Value("${app.pair-terms.enabled:false}")
    private boolean enabled;

    public record Offer(String token, int version, String eventName,
                        @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime startsAt,
                        @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime freeUntil, BigDecimal pricePerPlayer, BigDecimal pairPrice,
                        BigDecimal lateObligation, String currency, String category, String regulationUrl) {}

    public record Cancellation(String token, boolean legacy, boolean late, boolean canLeave, boolean canReplace,
                               @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime freeUntil, String currency, BigDecimal obligation,
                               BigDecimal alreadyPaid, BigDecimal remainingDue, BigDecimal refundable,
                               String paymentInstructions, String organizerContact) {}

    public record BookingTerms(Offer terms, boolean canAccept, boolean accepted) {}

    @Transactional(readOnly = true)
    public Optional<Offer> offer(Long tournamentId) {
        return tournaments.find(tournamentId).filter(this::canOffer).map(this::offerFor);
    }

    @Transactional(readOnly = true)
    public Optional<Offer> offer(Long tournamentId, Long playerId) {
        return offer(tournamentId).filter(ignored -> registrations
                .activeForPlayer(tournamentId, playerId)
                .map(row -> canFormFromSolo(row.getId(), row.getMainPlayerId(),
                        row.getPartner() != null, row.getStatus())).orElse(true));
    }

    boolean canFormFromSolo(View row) {
        return canFormFromSolo(row.id(), row.mainPlayerId(), row.partner() != null, row.status());
    }

    private boolean canFormFromSolo(Long id, Long mainPlayerId, boolean hasPartner, RegistrationStatus status) {
        return mainPlayerId == null && !hasPartner
                && (status == RegistrationStatus.SOLO_SEARCH || status == RegistrationStatus.SOLO_ADD_LATER
                    || status == RegistrationStatus.WAITLIST)
                && !hasUnassignedPayment(id);
    }

    boolean canOffer(TournamentCard tournament) {
        return enabled && tournament.fields().tipo() == TournamentType.AMERICANO_TEAMS
                && isCancellable(tournament)
                && tournament.fields().estado() == TournamentStatus.REGISTRO_ABIERTO;
    }

    Optional<Offer> validateNewBooking(Long tournamentId, String token) {
        if (!enabled && token == null) return Optional.empty();
        var tournament = lock(tournamentId);
        if (!canOffer(tournament)) {
            if (token != null) throw conflict("PAIR_TERMS_CHANGED");
            return Optional.empty();
        }
        var offer = offerFor(tournament);
        requireToken(offer.token(), token);
        return Optional.of(offer);
    }

    @Transactional(readOnly = true)
    public BookingTerms bookingTerms(Long tournamentId, Long playerId) {
        var registration = activeRegistration(tournamentId, playerId);
        var tournament = registration.getTournament();
        if (registration.hasAcceptedPairTerms()) {
            return new BookingTerms(acceptedOffer(tournament, registration.getTerms()), false, true);
        }
        boolean eligible = canAccept(tournament, registration, playerId);
        return new BookingTerms(eligible ? offerFor(tournament) : null, eligible, false);
    }

    @Transactional
    public BookingTerms accept(Long tournamentId, Long playerId, String token) {
        var tournament = lock(tournamentId);
        var registration = activeRegistration(tournamentId, playerId);
        if (registration.hasAcceptedPairTerms() && Objects.equals(registration.getPairBookedBy(), playerId)) {
            return new BookingTerms(acceptedOffer(tournament, registration.getTerms()), false, true);
        }
        if (!canAccept(tournament, registration, playerId)) throw conflict("PAIR_TERMS_UNAVAILABLE");
        var offer = offerFor(tournament);
        requireToken(offer.token(), token);
        var rows = members(registration);
        registrations.setTerms(rows.stream().map(PairRegistration::getId).toList(),
                acceptedSnapshot(offer, playerId, now()));
        rows.stream().filter(row -> !row.getPlayer().id().equals(playerId)).forEach(row ->
                notifications.sendPairTermsNotice(row.getPlayer(), offer, tournament.fields().clubId(), row.getStatus()));
        return new BookingTerms(offer, false, true);
    }

    static Terms acceptedSnapshot(Offer offer, long booker, LocalDateTime acceptedAt) {
        return new Terms(offer.version(), acceptedAt, booker, offer.pricePerPlayer(), offer.currency(),
                offer.freeUntil().toLocalDateTime(), PairCancellationPolicy.LATE_FRACTION);
    }

    @Transactional(readOnly = true)
    public boolean hasActivePartner(Long tournamentId, Long playerId) {
        return members(activeRegistration(tournamentId, playerId)).size() > 1;
    }

    @Transactional(readOnly = true)
    public Cancellation cancellation(Long tournamentId, Long playerId) {
        return cancellation(activeRegistration(tournamentId, playerId));
    }

    Cancellation cancellationFor(long registrationId) {
        return cancellation(registration(registrationId));
    }

    private Cancellation cancellation(PairRegistration row) {
        var tournament = row.getTournament();
        if (!isCancellable(tournament)) throw conflict("PAIR_CANCELLATION_UNAVAILABLE");
        var participants = members(row).stream().map(member -> member.getPlayer().id()).sorted().toList();
        boolean hasPartner = participants.size() > 1;
        if (!row.hasAcceptedPairTerms()) {
            String token = token(row.getId(), row.getRegistrationDate(), row.getPairBookingId(), participants, "legacy");
            return new Cancellation(token, true, false, hasPartner && canCancelRegistration(tournament), hasPartner,
                    null, null, null, null, null, null, null, null);
        }

        var terms = row.getTerms();
        String currency = terms.currency();
        BigDecimal total = amountPaid(row.getPairBookingId(), currency);
        var quote = PairCancellationPolicy.quoteFromTerms(terms.freeUntil(), now(),
                terms.pricePerPlayer(), terms.lateFraction(), total, false);
        var fields = tournament.fields();
        String organizerContact = fields.contact().contactoOrganizador();
        String token = token(row.getPairBookingId(), terms.version(), quote, currency, participants,
                fields.paymentInstructions(), organizerContact);
        return new Cancellation(token, false, quote.late(), hasPartner, hasPartner, offset(quote.freeUntil()), currency,
                quote.obligation(), quote.alreadyPaid(), quote.remainingDue(), quote.refundable(),
                fields.paymentInstructions(), organizerContact);
    }

    private boolean canCancelRegistration(TournamentCard tournament) {
        var fields = tournament.fields();
        return LocalDateTime.now().isBefore(TournamentCard.effectiveCancellationDeadline(
                fields.fechaInicio(), fields.horaInicio(), fields.deadlineCancelacion()));
    }

    BigDecimal amountPaid(UUID bookingId, String currency) {
        var paid = payments.forBooking(bookingId).stream()
                .filter(p -> Boolean.TRUE.equals(p.active()) && p.details().status() == PaymentStatus.PAID)
                .map(Payments.Entry::details)
                .toList();
        if (paid.stream().anyMatch(p -> !currency.equalsIgnoreCase(p.currency()))) {
            throw conflict("PAIR_PAYMENT_REVIEW_REQUIRED");
        }
        return paid.stream().map(Payments.Details::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    boolean isCancellable(TournamentCard tournament) {
        var fields = tournament.fields();
        return isCancellable(fields.modalidad(), fields.fechaInicio(), fields.horaInicio(),
                tournament.isActive(), fields.estado());
    }

    static boolean isCancellable(Modalidad modality, LocalDate date, LocalTime time,
                                 Boolean active, TournamentStatus status) {
        return modality == Modalidad.DOBLES && date.atTime(time).isAfter(now()) && Boolean.TRUE.equals(active)
                && status != TournamentStatus.CANCELADO && status != TournamentStatus.FINALIZADO;
    }

    void saveCancellation(long registrationId, Long playerId, Cancellation quote) {
        var row = registration(registrationId);
        ledger.recordCancellation(new PairSettlements.Cancellation(row.getPairBookingId(),
                row.getTournament().id(), playerId, now(), row.getTerms().version(), quote.currency(),
                quote.obligation(), quote.alreadyPaid(), quote.remainingDue(), quote.refundable(),
                PairSettlementService.names(members(row)), false));
    }

    int memberCount(long registrationId) {
        return members(registration(registrationId)).size();
    }

    List<Long> memberIds(long registrationId) {
        return members(registration(registrationId)).stream().map(PairRegistration::getId).toList();
    }

    List<PairRegistration> members(PairRegistration row) {
        if (!Boolean.TRUE.equals(row.getIsActive())) return List.of();
        if (!Boolean.TRUE.equals(row.getIsDoubleRegistration())) return List.of(row);

        var matches = registrations.roster(row.getTournament().id()).stream()
                .filter(other -> !Objects.equals(other.getId(), row.getId()))
                .filter(other -> Boolean.TRUE.equals(other.getIsActive()))
                .filter(other -> Boolean.TRUE.equals(other.getIsDoubleRegistration()))
                .filter(other -> belongsToPair(row, other))
                .toList();
        if (matches.size() > 1) throw conflict("PAIR_MEMBERSHIP_AMBIGUOUS");
        return matches.isEmpty() ? List.of(row) : List.of(row, matches.get(0));
    }

    private boolean belongsToPair(PairRegistration row, PairRegistration other) {
        UUID booking = row.getPairBookingId();
        if (booking != null || other.getPairBookingId() != null) {
            return booking != null && booking.equals(other.getPairBookingId());
        }

        Long playerId = row.getPlayer().id();
        Long otherPlayerId = other.getPlayer().id();
        var partner = row.getPartner();
        var otherPartner = other.getPartner();
        if (partner != null && !otherPlayerId.equals(partner.id())
                || otherPartner != null && !playerId.equals(otherPartner.id())) {
            return false;
        }
        if (partner != null || otherPartner != null) return true;

        Long main = row.getMainPlayerId();
        return main != null && main.equals(other.getMainPlayerId())
                && (main.equals(playerId) || main.equals(otherPlayerId));
    }

    TournamentCard lock(Long tournamentId) {
        return tournaments.lock(tournamentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    PairRegistration activeRegistration(Long tournamentId, Long playerId) {
        return registrations.activeForPlayer(tournamentId, playerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private PairRegistration registration(long id) {
        return registrations.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    static void requireToken(String expected, String actual) {
        if (!expected.equals(actual)) throw conflict("PAIR_TERMS_CHANGED");
    }

    private boolean canAccept(TournamentCard tournament, PairRegistration row, Long playerId) {
        if (!canOffer(tournament) || row.getPairBookingId() == null || !Objects.equals(row.getPairBookedBy(), playerId)
                || row.getStatus() != RegistrationStatus.CONFIRMED && row.getStatus() != RegistrationStatus.WAITLIST) {
            return false;
        }
        var rows = members(row);
        return rows.size() == 2 && rows.stream().noneMatch(PairRegistration::hasAcceptedPairTerms)
                && !hasUnassignedPayments(rows);
    }

    boolean hasUnassignedPayments(List<PairRegistration> rows) {
        return rows.stream().map(PairRegistration::getId).anyMatch(this::hasUnassignedPayment);
    }

    private boolean hasUnassignedPayment(Long registrationId) {
        return payments.forRegistration(registrationId).stream()
                .filter(payment -> Boolean.TRUE.equals(payment.active()) && payment.pairBookingId() == null)
                .map(payment -> payment.details().status())
                .anyMatch(status -> status == PaymentStatus.PAID || status == PaymentStatus.PROCESSING
                        || status == PaymentStatus.PENDING);
    }

    private Offer offerFor(TournamentCard tournament) {
        var fields = tournament.fields();
        var start = startsAt(tournament);
        return offer(tournament.id(), fields.nombre(), fields.categoriaNivel(), fields.faqUrl(), start,
                start.minusHours(3), tournament.pairTermsVersion(), fields.precio(), fields.moneda(),
                PairCancellationPolicy.LATE_FRACTION);
    }

    Offer acceptedOffer(TournamentCard tournament, Terms terms) {
        var fields = tournament.fields();
        return offer(tournament.id(), fields.nombre(), fields.categoriaNivel(), fields.faqUrl(),
                startsAt(tournament), terms.freeUntil(), terms.version(),
                terms.pricePerPlayer(), terms.currency(), terms.lateFraction());
    }

    private Offer offer(Long eventId, String name, Nivel level, String faq, LocalDateTime start,
                        LocalDateTime deadline, int version, BigDecimal price, String currency, BigDecimal fraction) {
        String category = level == null ? null : level.name();
        var quote = PairCancellationPolicy.quoteFromTerms(deadline, deadline.plusSeconds(1), price,
                fraction, BigDecimal.ZERO, false);
        String token = token(eventId, version, name, start, deadline, price, currency, category, faq, fraction);
        return new Offer(token, version, name, offset(start), offset(deadline), price,
                quote.pairPrice(), quote.obligation(), currency, category, faq);
    }

    static LocalDateTime now() { return LocalDateTime.now(EVENT_ZONE); }

    static LocalDateTime startsAt(TournamentCard tournament) {
        var fields = tournament.fields();
        return fields.fechaInicio().atTime(fields.horaInicio());
    }

    private static OffsetDateTime offset(LocalDateTime time) {
        return time.atZone(EVENT_ZONE).toOffsetDateTime();
    }

    private static String token(Object... values) {
        return UUID.nameUUIDFromBytes(java.util.Arrays.deepToString(values).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static ResponseStatusException conflict(String code) {
        return new ResponseStatusException(HttpStatus.CONFLICT, code);
    }
}
