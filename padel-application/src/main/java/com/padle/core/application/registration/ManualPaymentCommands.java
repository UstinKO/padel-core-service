package com.padle.core.application.registration;

import com.padle.core.application.registration.Payments.Details;
import com.padle.core.application.registration.Payments.Entry;
import com.padle.core.application.tournament.TournamentCardStore;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Запись ручной оплаты через общий путь формы организатора и принятия чека. */
public class ManualPaymentCommands {
    private static final String DEFAULT_CURRENCY = "ARS";
    public static final String PARTNER_PAYMENT_MARKER = "PARTNER_PAYMENT";
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999.99");
    private static final Set<String> RECEIPT_CURRENCIES = Set.of(DEFAULT_CURRENCY, "USD", "USDT");
    private static final Set<PaymentStatus> LINKABLE = Set.of(PaymentStatus.PENDING, PaymentStatus.PROCESSING,
            PaymentStatus.FAILED, PaymentStatus.PAID);
    private static final System.Logger LOG = System.getLogger(ManualPaymentCommands.class.getName());

    private final Payments payments;
    private final PairRegistrations registrations;
    private final TournamentCardStore tournaments;
    private final BiConsumer<Long, Set<Long>> synchronizeAttendance;

    public ManualPaymentCommands(Payments payments, PairRegistrations registrations, TournamentCardStore tournaments,
                                 BiConsumer<Long, Set<Long>> synchronizeAttendance) {
        this.payments = payments;
        this.registrations = registrations;
        this.tournaments = tournaments;
        this.synchronizeAttendance = synchronizeAttendance;
    }

    /** Записывает платёж в уже открытой транзакции проверки чека. */
    public long confirmReceipt(long registrationId, Confirmation decision, long ownerId) {
        var row = registrations.find(registrationId).orElseThrow(ReceiptPaymentConflict::new);
        var existing = ownActivePayments(row).toList();
        if (existing.size() > 1 || decision.amount() == null || decision.amount().signum() <= 0
                || decision.amount().precision() > 10 || decision.amount().scale() > 2
                || decision.currency() == null || !RECEIPT_CURRENCIES.contains(decision.currency())
                || decision.method() == null) {
            throw new ReceiptPaymentConflict();
        }
        var payment = existing.stream().findFirst();
        payment.ifPresent(entry -> validateReceiptPayment(entry, row, decision));
        var paid = payment.filter(entry -> entry.details().status() == PaymentStatus.PAID);
        if (paid.isPresent()) {
            return paid.orElseThrow().id();
        }
        var update = new Update(row.getId(), payment.map(Entry::id).orElse(null), payment.isPresent(), false,
                Boolean.TRUE.equals(row.getAttended()), Boolean.TRUE.equals(row.getParticipationConfirmed()),
                decision.amount(), decision.currency(), PaymentStatus.PAID, decision.method(),
                payment.map(entry -> entry.details().transactionId()).orElse(null),
                payment.map(entry -> entry.details().notes()).orElse(null), null, null, null);
        save(row.getTournament().id(), List.of(update), ownerId);
        return ownActivePayments(row).findFirst().orElseThrow(ReceiptPaymentConflict::new).id();
    }

    private Stream<Entry> ownActivePayments(PairRegistration row) {
        return payments.forRegistration(row.getId()).stream()
                .filter(payment -> Boolean.TRUE.equals(payment.active())
                        && isOwnPayment(payment.pairBookingId(), payment.details().notes(), row.getPairBookingId()));
    }

    private static void validateReceiptPayment(Entry payment, PairRegistration row, Confirmation decision) {
        var details = payment.details();
        var status = details.status();
        if ((row.getCancellationDate() != null && payment.createdAt().isBefore(row.getCancellationDate()))
                || status == null || !LINKABLE.contains(status)
                || (status == PaymentStatus.PAID && (details.amount().compareTo(decision.amount()) != 0
                    || !decision.currency().equals(details.currency()) || decision.method() != details.paymentMethod()))) {
            throw new ReceiptPaymentConflict();
        }
    }

    /** Требует общей транзакции для турнира, регистраций, платёжных строк и синхронизации состава. */
    public void save(Long tournamentId, List<Update> updates, Long updatedBy) {
        tournaments.lock(tournamentId);
        var presenceChanges = updates.stream()
                .map(update -> savePaymentRow(tournamentId, update, updatedBy))
                .flatMap(Optional::stream)
                .collect(Collectors.toSet());
        synchronizeAttendance.accept(tournamentId, presenceChanges);
    }

    private Optional<Long> savePaymentRow(Long tournamentId, Update update, Long updatedBy) {
        Long registrationId = update.registrationId();
        var row = Optional.ofNullable(registrationId).flatMap(registrations::lock)
                .filter(registration -> registration.getTournament().id().equals(tournamentId))
                .orElseThrow(() -> new MissingPaymentData("Registration not found: " + registrationId));
        if (update.originalAttended() != null
                && !Objects.equals(update.originalPairBookingId(), row.getPairBookingId())) {
            throw new StaleAttendance();
        }
        var existingPaymentId = existingPaymentId(update, row);

        boolean wasPresent = Boolean.TRUE.equals(update.partnerRow() ? row.getPartnerAttended() : row.getAttended());
        boolean attended = update.originalAttended() != null && update.originalAttended() == update.attended()
                ? wasPresent : update.attended();
        if (update.partnerRow()) {
            registrations.setGuestAttendance(registrationId, attended);
        } else {
            boolean confirmed = update.originalParticipationConfirmed() != null
                    && update.originalParticipationConfirmed() == update.participationConfirmed()
                    ? Boolean.TRUE.equals(row.getParticipationConfirmed()) : update.participationConfirmed();
            registrations.setPlayerAttendance(registrationId, attended, confirmed);
        }

        if (existingPaymentId.isPresent()) {
            updatePayment(row, update, existingPaymentId.orElseThrow());
        } else if (hasPaymentData(update)) {
            createManualPayment(row, update, updatedBy);
        }
        return wasPresent != attended || attended ? Optional.of(registrationId) : Optional.empty();
    }

    private Optional<Long> existingPaymentId(Update update, PairRegistration row) {
        if (update.hasPayment() && update.paymentId() != null) {
            return Optional.of(update.paymentId());
        }
        return payments.forRegistration(row.getId()).stream()
                .filter(entry -> Boolean.TRUE.equals(entry.active()) && forSlot(entry, row.getPairBookingId(), update.partnerRow()))
                .map(Entry::id).findFirst();
    }

    private void updatePayment(PairRegistration row, Update update, Long paymentId) {
        var payment = payments.find(paymentId)
                .filter(entry -> entry.registrationId().equals(row.getId())
                        && Objects.equals(entry.pairBookingId(), row.getPairBookingId()))
                .orElseThrow(() -> new MissingPaymentData("Payment not found: " + paymentId));
        var previous = payment.details();
        var details = previous.toBuilder()
                .amount(update.amount() == null ? previous.amount() : normalizeAmount(update.amount()))
                .currency(Optional.ofNullable(update.currency()).orElse(previous.currency()))
                .status(Optional.ofNullable(update.paymentStatus()).orElse(PaymentStatus.PAID))
                .paymentMethod(update.paymentMethod());
        applyNotes(details, update);
        var transaction = nonBlankTransactionId(update);
        transaction.filter(candidate -> !candidate.equals(previous.transactionId())).ifPresent(candidate -> {
            // Сохраняем порядок dirty checking перед запросом уникальности реквизита.
            payments.update(paymentId, details.build());
            requireUniqueTransaction(candidate, Optional.of(paymentId));
        });
        details.transactionId(null);
        transaction.ifPresent(details::transactionId);
        if (update.paymentStatus() == PaymentStatus.PAID && previous.paymentDate() == null) {
            details.paymentDate(LocalDateTime.now());
        }
        payments.update(paymentId, details.build());
    }

    private void createManualPayment(PairRegistration row, Update update, Long updatedBy) {
        var status = Optional.ofNullable(update.paymentStatus()).orElse(PaymentStatus.PAID);
        var details = Details.builder().amount(normalizeAmount(update.amount()))
                .currency(Optional.ofNullable(update.currency()).orElse(DEFAULT_CURRENCY))
                .status(status).paymentMethod(update.paymentMethod());
        nonBlankTransactionId(update).ifPresent(candidate -> {
            requireUniqueTransaction(candidate, Optional.empty());
            details.transactionId(candidate);
        });
        if (status == PaymentStatus.PAID) {
            details.paymentDate(LocalDateTime.now());
        }
        applyNotes(details, update);
        payments.create(row.getId(), row.getPairBookingId(), updatedBy, details.build());
    }

    private static Optional<String> nonBlankTransactionId(Update update) {
        return Optional.ofNullable(update.transactionId()).filter(candidate -> !candidate.isBlank());
    }

    private void requireUniqueTransaction(String candidate, Optional<Long> paymentId) {
        payments.idForTransaction(candidate)
                .filter(existing -> paymentId.filter(existing::equals).isEmpty())
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("El ID de transacción '" + candidate + "' ya está en uso");
                });
    }

    private static boolean hasPaymentData(Update update) {
        return (update.amount() != null && update.amount().signum() > 0) || update.paymentStatus() != null
                || update.paymentMethod() != null || (update.notes() != null && !update.notes().isBlank())
                || (update.transactionId() != null && !update.transactionId().isBlank());
    }

    private static void applyNotes(Details.DetailsBuilder details, Update update) {
        String notes = update.partnerRow() ? PARTNER_PAYMENT_MARKER + Optional.ofNullable(update.notes())
                .filter(value -> !value.isBlank()).map(value -> "|" + value).orElse("") : update.notes();
        details.notes(notes);
    }

    public static boolean isOwnPayment(UUID paymentBookingId, String notes, UUID registrationBookingId) {
        return Objects.equals(paymentBookingId, registrationBookingId) && !isPartnerPayment(notes);
    }

    public static boolean isPartnerPayment(String notes) {
        return notes != null && notes.startsWith(PARTNER_PAYMENT_MARKER);
    }

    public static boolean forSlot(Entry entry, UUID bookingId, boolean guest) {
        return Objects.equals(entry.pairBookingId(), bookingId) && isPartnerPayment(entry.details().notes()) == guest;
    }

    private static BigDecimal normalizeAmount(BigDecimal amount) {
        if (amount == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal scaled = amount.setScale(2, RoundingMode.HALF_UP);
        if (scaled.compareTo(MAX_AMOUNT) > 0) {
            LOG.log(System.Logger.Level.WARNING,
                    "Сумма {0} превышает допустимую сумму {1}, применяется ограничение", scaled, MAX_AMOUNT);
            return MAX_AMOUNT;
        }
        return scaled;
    }

    public record Update(Long registrationId, Long paymentId, boolean hasPayment, boolean partnerRow, boolean attended,
                         boolean participationConfirmed, BigDecimal amount, String currency, PaymentStatus paymentStatus,
                         PaymentMethod paymentMethod, String transactionId, String notes, Boolean originalAttended,
                         Boolean originalParticipationConfirmed, UUID originalPairBookingId) {}

    public record Confirmation(BigDecimal amount, String currency, PaymentMethod method) {}

    public static final class MissingPaymentData extends RuntimeException {
        public MissingPaymentData(String message) {
            super(message);
        }
    }

    public static final class StaleAttendance extends RuntimeException {
        public StaleAttendance() {
            super("admin.payments.presence.stale");
        }
    }

    public static final class ReceiptPaymentConflict extends RuntimeException {
        public ReceiptPaymentConflict() {
            super("RECEIPT_PAYMENT_CONFLICT");
        }
    }
}
