package com.padle.core.padelcoreservice.service;

import com.padle.core.web.admin.AdminPayments;

import com.padle.core.application.registration.ManualPaymentCommands;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.PaymentMethod;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.Payments;
import com.padle.core.application.registration.Payments.Details;
import com.padle.core.application.registration.Payments.Entry;
import com.padle.core.application.registration.RegistrationPairPositions;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.padelcoreservice.dto.CurrencyPaymentBreakdownDto;
import com.padle.core.padelcoreservice.dto.PaymentDto;
import com.padle.core.padelcoreservice.dto.PaymentManagementViewDto;
import com.padle.core.padelcoreservice.dto.PaymentMethodAmountDto;
import com.padle.core.padelcoreservice.dto.PaymentUpdateDto;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.mapper.PaymentMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentService implements AdminPayments {
    private static final String PARTNER_PAYMENT_MARKER = ManualPaymentCommands.PARTNER_PAYMENT_MARKER;
    private static final String DEFAULT_CURRENCY = "ARS";
    private static final Set<RegistrationStatus> PAYMENT_ROSTER = Set.of(RegistrationStatus.CONFIRMED,
            RegistrationStatus.PARTNER_INVITED, RegistrationStatus.PAIR_REGISTERED, RegistrationStatus.WAITLIST,
            RegistrationStatus.SOLO_SEARCH, RegistrationStatus.SOLO_ADD_LATER);

    private final Payments payments;
    private final PairRegistrations registrations;
    private final PaymentMapper paymentMapper;
    private final ManualPaymentCommands manualPayments;
    private final TournamentCardStore tournaments;

    public List<PaymentDto> getPaymentsByRegistration(Long registrationId) {
        return paymentDtos(payments.forRegistration(registrationId));
    }

    public List<PaymentDto> getPaymentsByTournament(Long tournamentId) {
        return paymentDtos(payments.forTournament(tournamentId));
    }

    public List<PaymentDto> getPaymentsByPlayer(Long playerId) {
        return paymentDtos(payments.forPlayer(playerId));
    }

    private List<PaymentDto> paymentDtos(List<Entry> entries) {
        return entries.stream().map(paymentMapper::toDto).collect(Collectors.toCollection(ArrayList::new));
    }

    public BigDecimal getTotalPaidByTournament(Long tournamentId) {
        return payments.totalPaid(tournamentId);
    }

    @Transactional
    public PaymentDto createPayment(Long registrationId, BigDecimal amount,
                                    PaymentMethod method, Long createdBy) {
        var row = registrations.find(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));
        tournaments.lock(row.getTournament().id());
        var details = Details.builder().amount(amount).currency(defaultCurrency(row)).status(PaymentStatus.PENDING)
                .paymentMethod(method).build();
        var payment = payments.create(registrationId, row.getPairBookingId(), createdBy, details);
        log.info("Создан платёж {} для регистрации {}", payment.id(), registrationId);
        return paymentMapper.toDto(payment);
    }

    @Transactional
    public PaymentDto confirmPayment(Long paymentId, String transactionId, String provider) {
        var payment = paymentForUpdate(paymentId);
        var details = payment.details().toBuilder().status(PaymentStatus.PAID).paymentDate(LocalDateTime.now())
                .transactionId(transactionId).paymentProvider(provider).build();
        return paymentMapper.toDto(payments.update(paymentId, details));
    }

    @Transactional
    public PaymentDto markAsFailed(Long paymentId, String errorMessage) {
        var payment = paymentForUpdate(paymentId);
        var details = payment.details().toBuilder().status(PaymentStatus.FAILED).notes(errorMessage).build();
        return paymentMapper.toDto(payments.update(paymentId, details));
    }

    @Transactional
    public PaymentDto refundPayment(Long paymentId, String reason, Long updatedBy) {
        var payment = paymentForUpdate(paymentId);
        if (payment.details().status() != PaymentStatus.PAID) {
            throw new IllegalStateException("Cannot refund non-paid payment");
        }
        String notes = Optional.ofNullable(payment.details().notes()).map(value -> value + "\n").orElse("")
                + "Refund: " + reason;
        var details = payment.details().toBuilder().status(PaymentStatus.REFUNDED).notes(notes).build();
        return paymentMapper.toDto(payments.update(paymentId, details));
    }

    private Entry paymentForUpdate(long paymentId) {
        var payment = payments.find(paymentId).orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        if (payment.pairBookingId() != null) {
            tournaments.lock(payment.tournamentId());
        }
        return payment;
    }

    @Transactional
    public PaymentDto registerOfflinePayment(Long registrationId, BigDecimal amount,
                                             PaymentMethod method, String notes, Long createdBy) {
        log.info("Registering offline payment for registration {}", registrationId);

        PaymentDto payment = createPayment(registrationId, amount, method, createdBy);

        // Сразу подтверждаем офлайн платеж
        return confirmPayment(payment.getId(), "OFFLINE_" + System.currentTimeMillis(), "MANUAL");
    }

    public PaymentStats getPaymentStatsByTournament(Long tournamentId) {
        var entries = payments.forTournament(tournamentId);
        var paid = entries.stream().map(Entry::details).filter(details -> details.status() == PaymentStatus.PAID)
                .toList();
        return PaymentStats.builder()
                .totalPayments(entries.size())
                .paidPayments(paid.size())
                .totalAmount(paid.stream().map(Details::amount).reduce(BigDecimal.ZERO, BigDecimal::add))
                .build();
    }

    public List<PaymentManagementViewDto> getPaymentManagementData(Long tournamentId) {
        var roster = registrations.orderedRoster(tournamentId);
        var paymentsByRegistration = payments.forTournament(tournamentId).stream()
                .collect(Collectors.groupingBy(Entry::registrationId));
        var positions = RegistrationPairPositions.computeDisplayedPositions(
                roster.stream().map(PairRegistration::pairPosition).toList());

        return roster.stream()
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()) && row.getStatus() != null
                        && PAYMENT_ROSTER.contains(row.getStatus()))
                .flatMap(row -> paymentRows(row, paymentsByRegistration.getOrDefault(row.getId(), List.of()), positions))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private Stream<PaymentManagementViewDto> paymentRows(PairRegistration row, List<Entry> rowPayments,
                                                         Map<Long, Integer> positions) {
        boolean reserve = row.getStatus() == RegistrationStatus.WAITLIST
                || row.getStatus() == RegistrationStatus.SOLO_SEARCH || row.getStatus() == RegistrationStatus.SOLO_ADD_LATER;
        boolean doubleRegistration = Boolean.TRUE.equals(row.getIsDoubleRegistration());
        boolean main = !doubleRegistration || row.getMainPlayerId() == null
                || row.getPlayer().id().equals(row.getMainPlayerId());
        var player = playerRow(row, main, doubleRegistration, reserve);
        player.setPosition(positions.getOrDefault(player.getPairGroupId(), row.getPosition()));
        fillPayment(player, rowPayments, row.getPairBookingId(), defaultCurrency(row));

        boolean textGuest = main && doubleRegistration && row.getPartner() == null
                && row.getPartnerFirstName() != null && !row.getPartnerFirstName().isBlank();
        if (!textGuest) {
            return Stream.of(player);
        }
        var guest = guestRow(row, reserve);
        guest.setPosition(positions.getOrDefault(guest.getPairGroupId(), row.getPosition()));
        fillPayment(guest, rowPayments, row.getPairBookingId(), DEFAULT_CURRENCY);
        return Stream.of(player, guest);
    }

    private PaymentManagementViewDto playerRow(PairRegistration row, boolean main, boolean doubleRegistration,
                                                boolean reserve) {
        var player = row.getPlayer();
        var dto = new PaymentManagementViewDto();
        dto.setRegistrationId(row.getId());
        dto.setPairBookingId(row.getPairBookingId());
        dto.setPlayerId(player.id());
        dto.setPlayerName(participantName(player.nombre(), player.apellido(),
                doubleRegistration && row.getMainPlayerId() != null && !main));
        dto.setPlayerEmail(player.email());
        dto.setPlayerPhone(player.telefono());
        dto.setTelegramUsername(player.telegramUsername());
        dto.setWaitlistPosition(row.getWaitlistPosition());
        dto.setPairGroupId(Objects.requireNonNullElse(row.getMainPlayerId(), player.id()));
        dto.setAttended(Boolean.TRUE.equals(row.getAttended()));
        dto.setParticipationConfirmed(Boolean.TRUE.equals(row.getParticipationConfirmed()));
        dto.setMainRow(main);
        dto.setDoubleRegistration(doubleRegistration);
        dto.setReserve(reserve);
        dto.setSolo(row.getTournament().fields().modalidad() == Modalidad.DOBLES && row.isRosterSingle());
        dto.setRegistrationStatus(row.getStatus().name());
        paymentMapper.participantSide(player, dto);
        dto.setPlayerLevel(Optional.ofNullable(player.nivelJugador()).map(Enum::name).orElse("SIN_ESPECIFICAR"));
        return dto;
    }

    private PaymentManagementViewDto guestRow(PairRegistration row, boolean reserve) {
        var dto = new PaymentManagementViewDto();
        dto.setRegistrationId(row.getId());
        dto.setPairBookingId(row.getPairBookingId());
        dto.setMainRegistrationId(row.getId());
        dto.setPartnerRow(true);
        dto.setPlayerName(participantName(row.getPartnerFirstName(), row.getPartnerLastName(), true));
        dto.setPlayerEmail(row.getPartnerEmail());
        dto.setPartnerPhone(row.getPartnerPhone());
        dto.setPartnerEmail(row.getPartnerEmail());
        dto.setWaitlistPosition(row.getWaitlistPosition());
        dto.setPairGroupId(row.getPlayer().id());
        dto.setAttended(Boolean.TRUE.equals(row.getPartnerAttended()));
        dto.setParticipationConfirmed(false);
        dto.setReserve(reserve);
        return dto;
    }

    private static String participantName(String first, String last, boolean partner) {
        return first + Optional.ofNullable(last).map(value -> " " + value).orElse("")
                + (partner ? " (compañero)" : "");
    }

    private void fillPayment(PaymentManagementViewDto dto, List<Entry> rowPayments, UUID bookingId,
                             String defaultCurrency) {
        rowPayments.stream()
                .filter(entry -> ManualPaymentCommands.forSlot(entry, bookingId, dto.isPartnerRow()))
                .findFirst()
                .ifPresentOrElse(entry -> {
                    var details = entry.details();
                    dto.setPaymentId(entry.id());
                    dto.setAmount(details.amount());
                    dto.setCurrency(details.currency());
                    dto.setPaymentStatus(details.status());
                    dto.setPaymentMethod(details.paymentMethod());
                    dto.setTransactionId(details.transactionId());
                    dto.setNotes(cleanNotes(details.notes()));
                    dto.setHasPayment(true);
                }, () -> dto.setCurrency(defaultCurrency));
    }

    private static String defaultCurrency(PairRegistration row) {
        return row.hasAcceptedPairTerms() ? row.getTerms().currency() : DEFAULT_CURRENCY;
    }

    // ==================== Разбивка по способу оплаты ====================

    /**
     * Агрегирует суммы оплаченных (PAID) платежей по валюте и способу оплаты — для
     * детализации общей суммы на странице платежей турнира. Строки-партнёры
     * (partnerRow) не исключаются: партнёр-гость ссылается на отдельную запись Payment
     * (маркер PARTNER_PAYMENT в notes), а не на тот же платёж основного игрока — оба
     * платежа независимы и оба учитываются. paymentMethod == null (PAID без выбранного
     * способа) попадает в результат отдельной группой с method == null, а не теряется.
     */
    public List<CurrencyPaymentBreakdownDto> getPaymentMethodBreakdown(List<PaymentManagementViewDto> players) {
        Map<String, Map<PaymentMethod, BigDecimal>> byCurrencyAndMethod = new LinkedHashMap<>();

        for (PaymentManagementViewDto player : players) {
            if (player.getPaymentStatus() != PaymentStatus.PAID) {
                continue;
            }
            BigDecimal amount = player.getAmount();
            if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            String currency = player.getCurrency() != null ? player.getCurrency() : "ARS";

            byCurrencyAndMethod
                    .computeIfAbsent(currency, c -> new LinkedHashMap<>())
                    .merge(player.getPaymentMethod(), amount, BigDecimal::add);
        }

        return byCurrencyAndMethod.entrySet().stream()
                .map(entry -> {
                    List<PaymentMethodAmountDto> byMethod = entry.getValue().entrySet().stream()
                            .map(e -> new PaymentMethodAmountDto(e.getKey(), e.getValue()))
                            .toList();
                    BigDecimal total = byMethod.stream()
                            .map(PaymentMethodAmountDto::getAmount)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    return new CurrencyPaymentBreakdownDto(entry.getKey(), total, byMethod);
                })
                .toList();
    }

    @Transactional
    public void savePaymentManagementData(Long tournamentId, List<PaymentUpdateDto> updates, Long updatedBy) {
        try {
            manualPayments.save(tournamentId, updates.stream().map(PaymentService::manualUpdate).toList(), updatedBy);
        } catch (ManualPaymentCommands.MissingPaymentData failure) {
            throw new ResourceNotFoundException(failure.getMessage());
        } catch (ManualPaymentCommands.StaleAttendance failure) {
            throw new InvalidStateException(failure.getMessage());
        }
    }

    private static ManualPaymentCommands.Update manualUpdate(PaymentUpdateDto dto) {
        return new ManualPaymentCommands.Update(dto.getRegistrationId(), dto.getPaymentId(), dto.isHasPayment(),
                dto.isPartnerRow(), dto.isAttended(), dto.isParticipationConfirmed(), dto.getAmount(), dto.getCurrency(),
                dto.getPaymentStatus(), dto.getPaymentMethod(), dto.getTransactionId(), dto.getNotes(),
                dto.getOriginalAttended(), dto.getOriginalParticipationConfirmed(), dto.getOriginalPairBookingId());
    }

    static boolean isOwnPayment(UUID paymentBookingId, String notes, UUID registrationBookingId) {
        return ManualPaymentCommands.isOwnPayment(paymentBookingId, notes, registrationBookingId);
    }

    static boolean isPartnerPayment(String notes) {
        return ManualPaymentCommands.isPartnerPayment(notes);
    }

    // Убирает маркер PARTNER_PAYMENT из notes для отображения в UI
    private String cleanNotes(String notes) {
        if (notes == null) return null;
        if (notes.startsWith(PARTNER_PAYMENT_MARKER + "|")) {
            return notes.substring(PARTNER_PAYMENT_MARKER.length() + 1);
        }
        if (notes.equals(PARTNER_PAYMENT_MARKER)) {
            return null;
        }
        return notes;
    }

    @lombok.Builder
    @lombok.Data
    public static class PaymentStats {
        private long totalPayments;
        private long paidPayments;
        private BigDecimal totalAmount;
    }
}
