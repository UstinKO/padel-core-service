package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PairRegistration.Terms;
import com.padle.core.application.registration.PairSettlements;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentCard;
import com.fasterxml.jackson.annotation.JsonFormat;

import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.persistence.tournament.PaymentRepository;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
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

    private final TournamentRepository tournaments;
    private final TournamentRegistrationRepository registrations;
    private final PaymentRepository payments;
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
        return tournaments.findById(tournamentId).filter(this::canOffer).map(this::offerFor);
    }

    @Transactional(readOnly = true)
    public Optional<Offer> offer(Long tournamentId, Long playerId) {
        return offer(tournamentId).filter(ignored -> registrations
                .findByTournamentIdAndPlayerIdAndIsActiveTrue(tournamentId, playerId)
                .map(row -> canFormFromSolo(row)).orElse(true));
    }

    boolean canFormFromSolo(TournamentRegistration row) {
        return canFormFromSolo(row.getId(), row.getMainPlayerId(), row.getPartner() != null, row.getStatus());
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

    boolean canOffer(Tournament tournament) {
        return enabled && tournament.getTipo() == TournamentType.AMERICANO_TEAMS
                && isCancellable(tournament)
                && tournament.getEstado() == TournamentStatus.REGISTRO_ABIERTO;
    }

    Offer validateNewBooking(Long tournamentId, String token) {
        if (!enabled && token == null) return null;
        Tournament tournament = lock(tournamentId);
        if (!canOffer(tournament)) {
            if (token != null) throw conflict("PAIR_TERMS_CHANGED");
            return null;
        }
        Offer offer = offerFor(tournament);
        requireToken(offer.token(), token);
        return offer;
    }

    @Transactional(readOnly = true)
    public BookingTerms bookingTerms(Long tournamentId, Long playerId) {
        TournamentRegistration registration = activeRegistration(tournamentId, playerId);
        Tournament tournament = registration.getTournament();
        if (accepted(registration)) {
            return new BookingTerms(acceptedOffer(tournament, registration), false, true);
        }
        boolean eligible = canAccept(tournament, registration, playerId);
        return new BookingTerms(eligible ? offerFor(tournament) : null, eligible, false);
    }

    @Transactional
    public BookingTerms accept(Long tournamentId, Long playerId, String token) {
        Tournament tournament = lock(tournamentId);
        TournamentRegistration registration = activeRegistration(tournamentId, playerId);
        if (accepted(registration) && Objects.equals(registration.getPairBookedBy(), playerId)) {
            return new BookingTerms(acceptedOffer(tournament, registration), false, true);
        }
        if (!canAccept(tournament, registration, playerId)) throw conflict("PAIR_TERMS_UNAVAILABLE");
        Offer offer = offerFor(tournament);
        requireToken(offer.token(), token);
        LocalDateTime acceptedAt = now();
        var rows = members(registration);
        rows.forEach(row -> recordAcceptance(row, offer, playerId, acceptedAt));
        rows.stream().filter(row -> !row.getPlayer().getId().equals(playerId)).forEach(row ->
                notifications.sendPairTermsNotice(row.getPlayer(), offer, tournament.getClubId(), row.getStatus()));
        return new BookingTerms(offer, false, true);
    }

    static void recordAcceptance(TournamentRegistration row, Offer offer, Long booker, LocalDateTime acceptedAt) {
        row.setPairTermsVersion(offer.version());
        row.setPairTermsAcceptedAt(acceptedAt);
        row.setPairTermsAcceptedBy(booker);
        row.setPairTermsPricePerPlayer(offer.pricePerPlayer());
        row.setPairTermsCurrency(offer.currency());
        row.setPairTermsFreeUntil(offer.freeUntil().toLocalDateTime());
        row.setPairTermsLateFraction(PairCancellationPolicy.LATE_FRACTION);
    }

    static void copyAcceptance(TournamentRegistration source, TournamentRegistration target) {
        target.setPairTermsVersion(source.getPairTermsVersion());
        target.setPairTermsAcceptedAt(source.getPairTermsAcceptedAt());
        target.setPairTermsAcceptedBy(source.getPairTermsAcceptedBy());
        target.setPairTermsPricePerPlayer(source.getPairTermsPricePerPlayer());
        target.setPairTermsCurrency(source.getPairTermsCurrency());
        target.setPairTermsFreeUntil(source.getPairTermsFreeUntil());
        target.setPairTermsLateFraction(source.getPairTermsLateFraction());
    }

    static boolean accepted(TournamentRegistration row) {
        return row.hasAcceptedPairTerms();
    }

    @Transactional(readOnly = true)
    public boolean hasActivePartner(Long tournamentId, Long playerId) {
        return members(activeRegistration(tournamentId, playerId)).size() > 1;
    }

    @Transactional(readOnly = true)
    public Cancellation cancellation(Long tournamentId, Long playerId) {
        TournamentRegistration row = activeRegistration(tournamentId, playerId);
        return cancellation(row.getTournament(), row);
    }

    Cancellation cancellation(Tournament tournament, TournamentRegistration row) {
        if (!isCancellable(tournament)) throw conflict("PAIR_CANCELLATION_UNAVAILABLE");
        var participants = members(row).stream().map(r -> r.getPlayer().getId()).sorted().toList();
        boolean hasPartner = participants.size() > 1;
        boolean agreed = accepted(row);
        boolean canLeave = hasPartner && (agreed || tournament.canCancelRegistration());
        if (!agreed) {
            String token = token(row.getId(), row.getRegistrationDate(), row.getPairBookingId(), participants, "legacy");
            return new Cancellation(token, true, false, canLeave, hasPartner, null, null,
                    null, null, null, null, null, null);
        }

        String currency = row.getPairTermsCurrency();
        BigDecimal total = amountPaid(row.getPairBookingId(), currency);
        var quote = PairCancellationPolicy.quoteFromTerms(row.getPairTermsFreeUntil(), now(),
                row.getPairTermsPricePerPlayer(), row.getPairTermsLateFraction(), total, false);
        String token = token(row.getPairBookingId(), row.getPairTermsVersion(), quote, currency, participants,
                tournament.getPaymentInstructions(), tournament.getContactoOrganizador());
        return new Cancellation(token, false, quote.late(), canLeave, hasPartner, offset(quote.freeUntil()), currency,
                quote.obligation(), quote.alreadyPaid(), quote.remainingDue(), quote.refundable(),
                tournament.getPaymentInstructions(), tournament.getContactoOrganizador());
    }

    BigDecimal amountPaid(UUID bookingId, String currency) {
        var paid = payments.findByPairBookingId(bookingId).stream()
                .filter(p -> Boolean.TRUE.equals(p.getIsActive()) && p.getStatus() == PaymentStatus.PAID)
                .toList();
        if (paid.stream().anyMatch(p -> !currency.equalsIgnoreCase(p.getCurrency()))) {
            throw conflict("PAIR_PAYMENT_REVIEW_REQUIRED");
        }
        return paid.stream().map(p -> p.getAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    boolean isCancellable(Tournament tournament) {
        return isCancellable(tournament.getModalidad(), tournament.getFechaInicio(), tournament.getHoraInicio(),
                tournament.getIsActive(), tournament.getEstado());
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

    void saveCancellation(TournamentRegistration row, Long playerId, Cancellation quote) {
        ledger.recordCancellation(new PairSettlements.Cancellation(row.getPairBookingId(),
                row.getTournament().getId(), playerId, now(), row.getPairTermsVersion(), quote.currency(),
                quote.obligation(), quote.alreadyPaid(), quote.remainingDue(), quote.refundable(),
                PairSettlementService.names(members(row)), false));
    }

    int memberCount(long registrationId) {
        return members(registrations.getReferenceById(registrationId)).size();
    }

    List<TournamentRegistration> members(TournamentRegistration row) {
        if (!Boolean.TRUE.equals(row.getIsActive())) return List.of();
        if (!Boolean.TRUE.equals(row.getIsDoubleRegistration())) return List.of(row);

        var matches = registrations.findByTournamentId(row.getTournament().getId()).stream()
                .filter(other -> !Objects.equals(other.getId(), row.getId()))
                .filter(other -> Boolean.TRUE.equals(other.getIsActive()))
                .filter(other -> Boolean.TRUE.equals(other.getIsDoubleRegistration()))
                .filter(other -> belongsToPair(row, other))
                .toList();
        if (matches.size() > 1) throw conflict("PAIR_MEMBERSHIP_AMBIGUOUS");
        return matches.isEmpty() ? List.of(row) : List.of(row, matches.get(0));
    }

    private boolean belongsToPair(TournamentRegistration row, TournamentRegistration other) {
        UUID booking = row.getPairBookingId();
        if (booking != null || other.getPairBookingId() != null) {
            return booking != null && booking.equals(other.getPairBookingId());
        }

        Long playerId = row.getPlayer().getId();
        Long otherPlayerId = other.getPlayer().getId();
        var partner = row.getPartner();
        var otherPartner = other.getPartner();
        if (partner != null && !otherPlayerId.equals(partner.getId())
                || otherPartner != null && !playerId.equals(otherPartner.getId())) {
            return false;
        }
        if (partner != null || otherPartner != null) return true;

        Long main = row.getMainPlayerId();
        return main != null && main.equals(other.getMainPlayerId())
                && (main.equals(playerId) || main.equals(otherPlayerId));
    }

    Tournament lock(Long tournamentId) {
        return tournaments.lockById(tournamentId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    TournamentRegistration activeRegistration(Long tournamentId, Long playerId) {
        return registrations.findByTournamentIdAndPlayerIdAndIsActiveTrue(tournamentId, playerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    static void requireToken(String expected, String actual) {
        if (!expected.equals(actual)) throw conflict("PAIR_TERMS_CHANGED");
    }

    private boolean canAccept(Tournament tournament, TournamentRegistration row, Long playerId) {
        if (!canOffer(tournament) || row.getPairBookingId() == null || !Objects.equals(row.getPairBookedBy(), playerId)
                || row.getStatus() != RegistrationStatus.CONFIRMED && row.getStatus() != RegistrationStatus.WAITLIST) {
            return false;
        }
        var rows = members(row);
        return rows.size() == 2 && rows.stream().noneMatch(PairTermsService::accepted)
                && !hasUnassignedPayments(rows);
    }

    boolean hasUnassignedPayments(List<TournamentRegistration> rows) {
        return rows.stream().map(TournamentRegistration::getId).anyMatch(this::hasUnassignedPayment);
    }

    private boolean hasUnassignedPayment(Long registrationId) {
        return payments.findByRegistrationId(registrationId).stream().anyMatch(payment -> Boolean.TRUE.equals(payment.getIsActive()) && payment.getPairBookingId() == null
                        && (payment.getStatus() == PaymentStatus.PAID || payment.getStatus() == PaymentStatus.PROCESSING
                            || payment.getStatus() == PaymentStatus.PENDING));
    }

    private Offer offerFor(Tournament tournament) {
        LocalDateTime start = startsAt(tournament);
        LocalDateTime deadline = start.minusHours(3);
        BigDecimal price = tournament.getPrecio();
        return offer(tournament, start, deadline, tournament.getPairTermsVersion(), price, tournament.getMoneda(),
                PairCancellationPolicy.LATE_FRACTION);
    }

    Offer acceptedOffer(Tournament tournament, TournamentRegistration row) {
        return offer(tournament, startsAt(tournament), row.getPairTermsFreeUntil(), row.getPairTermsVersion(),
                row.getPairTermsPricePerPlayer(), row.getPairTermsCurrency(), row.getPairTermsLateFraction());
    }

    Offer acceptedOffer(TournamentCard tournament, Terms terms) {
        var fields = tournament.fields();
        return offer(tournament.id(), fields.nombre(), fields.categoriaNivel(), fields.faqUrl(),
                fields.fechaInicio().atTime(fields.horaInicio()), terms.freeUntil(), terms.version(),
                terms.pricePerPlayer(), terms.currency(), terms.lateFraction());
    }

    private Offer offer(Tournament tournament, LocalDateTime start, LocalDateTime deadline, int version,
                        BigDecimal price, String currency, BigDecimal fraction) {
        return offer(tournament.getId(), tournament.getNombre(), tournament.getCategoriaNivel(),
                tournament.getFaqUrl(), start, deadline, version, price, currency, fraction);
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

    static LocalDateTime startsAt(Tournament tournament) {
        return tournament.getFechaInicio().atTime(tournament.getHoraInicio());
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
