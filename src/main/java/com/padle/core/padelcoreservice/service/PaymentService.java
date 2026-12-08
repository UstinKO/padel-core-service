package com.padle.core.padelcoreservice.service;

import com.padle.core.persistence.tournament.RegistrationSnapshotMapper;
import com.padle.core.application.registration.RegistrationPairPositions;
import com.padle.core.padelcoreservice.dto.CurrencyPaymentBreakdownDto;
import com.padle.core.padelcoreservice.dto.PaymentDto;
import com.padle.core.padelcoreservice.dto.PaymentManagementViewDto;
import com.padle.core.padelcoreservice.dto.PaymentMethodAmountDto;
import com.padle.core.padelcoreservice.dto.PaymentUpdateDto;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.mapper.PaymentMapper;
import com.padle.core.persistence.tournament.Payment;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.application.registration.PaymentMethod;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.persistence.tournament.PaymentRepository;
import com.padle.core.padelcoreservice.receipts.ReceiptModels.Accept;
import com.padle.core.padelcoreservice.exception.AccountException;
import org.springframework.http.HttpStatus;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentService {
    private static final String PARTNER_PAYMENT_MARKER = "PARTNER_PAYMENT";

    private final PaymentRepository paymentRepository;
    private final TournamentRegistrationRepository registrationRepository;
    private final PaymentMapper paymentMapper;
    private final TeamPlayoffService teamPlayoffService;
    private final TournamentRepository tournamentRepository;

    // ==================== Базовые методы ====================

    public List<PaymentDto> getPaymentsByRegistration(Long registrationId) {
        return paymentRepository.findByRegistrationId(registrationId).stream()
                .map(paymentMapper::toDto)
                .collect(Collectors.toList());
    }

    public List<PaymentDto> getPaymentsByTournament(Long tournamentId) {
        return paymentRepository.findByTournamentId(tournamentId).stream()
                .map(paymentMapper::toDto)
                .collect(Collectors.toList());
    }

    public List<PaymentDto> getPaymentsByPlayer(Long playerId) {
        return paymentRepository.findByPlayerId(playerId).stream()
                .map(paymentMapper::toDto)
                .collect(Collectors.toList());
    }

    public BigDecimal getTotalPaidByTournament(Long tournamentId) {
        return paymentRepository.getTotalPaidByTournament(tournamentId);
    }

    // ==================== Создание платежей ====================

    @Transactional
    public PaymentDto createPayment(Long registrationId, BigDecimal amount,
                                    PaymentMethod method, Long createdBy) {
        log.info("Creating payment for registration {}: amount={}, method={}",
                registrationId, amount, method);

        TournamentRegistration registration = registrationRepository.findById(registrationId)
                .orElseThrow(() -> new ResourceNotFoundException("Registration not found"));

        tournamentRepository.lockById(registration.getTournament().getId());
        Payment payment = Payment.builder()
                .registration(registration)
                .pairBookingId(registration.getPairBookingId())
                .amount(amount)
                .currency(PairTermsService.accepted(registration) ? registration.getPairTermsCurrency() : "ARS")
                .status(PaymentStatus.PENDING)
                .paymentMethod(method)
                .createdBy(createdBy)
                .build();

        Payment savedPayment = paymentRepository.save(payment);
        log.info("Payment created with id: {}", savedPayment.getId());

        return paymentMapper.toDto(savedPayment);
    }

    // ==================== Обработка платежей ====================

    @Transactional
    public PaymentDto confirmPayment(Long paymentId, String transactionId, String provider) {
        log.info("Confirming payment {} with transaction {}", paymentId, transactionId);

        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        if (payment.getPairBookingId() != null) {
            tournamentRepository.lockById(payment.getRegistration().getTournament().getId());
        }

        payment.markAsPaid(payment.getPaymentMethod(), transactionId, provider);
        Payment updatedPayment = paymentRepository.save(payment);

        // Обновляем статус регистрации (если нужно)
        TournamentRegistration registration = payment.getRegistration();
        // Можно добавить логику: если есть оплата, то статус регистрации меняется
        // Например, registration.setPaymentStatus(PaymentStatus.PAID);

        log.info("Payment {} confirmed", paymentId);
        return paymentMapper.toDto(updatedPayment);
    }

    @Transactional
    public PaymentDto markAsFailed(Long paymentId, String errorMessage) {
        log.info("Marking payment {} as failed", paymentId);

        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        if (payment.getPairBookingId() != null) {
            tournamentRepository.lockById(payment.getRegistration().getTournament().getId());
        }

        payment.markAsFailed(errorMessage);
        Payment updatedPayment = paymentRepository.save(payment);

        return paymentMapper.toDto(updatedPayment);
    }

    @Transactional
    public PaymentDto refundPayment(Long paymentId, String reason, Long updatedBy) {
        log.info("Refunding payment {}: {}", paymentId, reason);

        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        if (payment.getPairBookingId() != null) {
            tournamentRepository.lockById(payment.getRegistration().getTournament().getId());
        }

        if (payment.getStatus() != PaymentStatus.PAID) {
            throw new IllegalStateException("Cannot refund non-paid payment");
        }

        payment.refund(reason);
        Payment updatedPayment = paymentRepository.save(payment);

        return paymentMapper.toDto(updatedPayment);
    }

    // ==================== Для офлайн платежей (ручной ввод) ====================

    @Transactional
    public long confirmReceiptPayment(long registrationId, Accept decision, long ownerId) {
        var row = registrationRepository.findById(registrationId).orElseThrow(PaymentService::receiptPaymentConflict);
        var existing = paymentRepository.findByRegistrationId(row.getId()).stream()
                .filter(p -> Boolean.TRUE.equals(p.getIsActive()) && isOwnPayment(p, row)).toList();
        if (existing.size() > 1 || decision.amount() == null || decision.amount().signum() <= 0
                || decision.amount().precision() > 10 || decision.amount().scale() > 2
                || !List.of("ARS", "USD", "USDT").contains(decision.currency()) || decision.method() == null) {
            throw receiptPaymentConflict();
        }
        var payment = existing.stream().findFirst();
        payment.ifPresent(p -> validateReceiptPayment(p, row, decision));
        if (payment.filter(p -> p.getStatus() == PaymentStatus.PAID).isPresent()) {
            return payment.orElseThrow().getId();
        }
        var update = new PaymentUpdateDto();
        update.setRegistrationId(row.getId());
        update.setAmount(decision.amount());
        update.setCurrency(decision.currency());
        update.setPaymentMethod(decision.method());
        update.setPaymentStatus(PaymentStatus.PAID);
        update.setAttended(Boolean.TRUE.equals(row.getAttended()));
        update.setParticipationConfirmed(Boolean.TRUE.equals(row.getParticipationConfirmed()));
        payment.ifPresent(p -> {
            update.setHasPayment(true);
            update.setPaymentId(p.getId());
            update.setTransactionId(p.getTransactionId());
            update.setNotes(p.getNotes());
        });
        savePaymentManagementData(row.getTournament().getId(), List.of(update), ownerId);
        return paymentRepository.findByRegistrationId(row.getId()).stream()
                .filter(p -> Boolean.TRUE.equals(p.getIsActive()) && isOwnPayment(p, row))
                .findFirst().orElseThrow(PaymentService::receiptPaymentConflict).getId();
    }

    private void validateReceiptPayment(Payment payment, TournamentRegistration row, Accept decision) {
        if ((row.getCancellationDate() != null && payment.getCreatedAt().isBefore(row.getCancellationDate()))
                || (payment.getStatus() != PaymentStatus.PENDING && payment.getStatus() != PaymentStatus.PROCESSING
                    && payment.getStatus() != PaymentStatus.FAILED && payment.getStatus() != PaymentStatus.PAID)
                || (payment.getStatus() == PaymentStatus.PAID && (payment.getAmount().compareTo(decision.amount()) != 0
                    || !decision.currency().equals(payment.getCurrency()) || decision.method() != payment.getPaymentMethod()))) {
            throw receiptPaymentConflict();
        }
    }

    private static AccountException receiptPaymentConflict() {
        return new AccountException(HttpStatus.CONFLICT, "RECEIPT_PAYMENT_CONFLICT");
    }

    @Transactional
    public PaymentDto registerOfflinePayment(Long registrationId, BigDecimal amount,
                                             PaymentMethod method, String notes, Long createdBy) {
        log.info("Registering offline payment for registration {}", registrationId);

        PaymentDto payment = createPayment(registrationId, amount, method, createdBy);

        // Сразу подтверждаем офлайн платеж
        return confirmPayment(payment.getId(), "OFFLINE_" + System.currentTimeMillis(), "MANUAL");
    }

    // ==================== Статистика ====================

    public PaymentStats getPaymentStatsByTournament(Long tournamentId) {
        List<Payment> payments = paymentRepository.findByTournamentId(tournamentId);

        long totalCount = payments.size();
        long paidCount = payments.stream()
                .filter(p -> p.getStatus() == PaymentStatus.PAID)
                .count();
        BigDecimal totalAmount = payments.stream()
                .filter(p -> p.getStatus() == PaymentStatus.PAID)
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return PaymentStats.builder()
                .totalPayments(totalCount)
                .paidPayments(paidCount)
                .totalAmount(totalAmount)
                .build();
    }

    @Transactional(readOnly = true)
    public List<PaymentManagementViewDto> getPaymentManagementData(Long tournamentId) {
        log.info("Getting payment management data for tournament: {}", tournamentId);

        List<TournamentRegistration> registrations = registrationRepository
                .findByTournamentIdOrderByPositionAscWaitlistPositionAsc(tournamentId);

        List<Payment> payments = paymentRepository.findByTournamentId(tournamentId);

        List<PaymentManagementViewDto> result = new java.util.ArrayList<>();

        registrations.stream()
                .filter(reg -> Boolean.TRUE.equals(reg.getIsActive()))
                .filter(reg -> reg.getStatus() == RegistrationStatus.CONFIRMED
                        || reg.getStatus() == RegistrationStatus.PARTNER_INVITED
                        || reg.getStatus() == RegistrationStatus.PAIR_REGISTERED
                        || reg.getStatus() == RegistrationStatus.WAITLIST
                        || reg.getStatus() == RegistrationStatus.SOLO_SEARCH
                        || reg.getStatus() == RegistrationStatus.SOLO_ADD_LATER)
                .forEach(reg -> {

                    boolean isReserve = reg.getStatus() == RegistrationStatus.WAITLIST
                            || reg.getStatus() == RegistrationStatus.SOLO_SEARCH
                            || reg.getStatus() == RegistrationStatus.SOLO_ADD_LATER;
                    boolean isDouble = Boolean.TRUE.equals(reg.getIsDoubleRegistration());
                    boolean isMainPlayer = !isDouble || reg.getMainPlayerId() == null
                            || reg.getMainPlayerId().equals(reg.getPlayer().getId());
                    boolean isPartnerInDb = isDouble
                            && reg.getMainPlayerId() != null
                            && !reg.getMainPlayerId().equals(reg.getPlayer().getId());

                    // ── Строка для любого игрока (главный или партнёр в БД) ──
                    PaymentManagementViewDto dto = new PaymentManagementViewDto();
                    dto.setRegistrationId(reg.getId());
                    dto.setPairBookingId(reg.getPairBookingId());
                    dto.setPlayerId(reg.getPlayer().getId());
                    dto.setPlayerName(reg.getPlayer().getNombre()
                            + (reg.getPlayer().getApellido() != null
                            ? " " + reg.getPlayer().getApellido() : "")
                            + (isPartnerInDb ? " (compañero)" : ""));
                    dto.setPlayerEmail(reg.getPlayer().getEmail());
                    dto.setPlayerPhone(reg.getPlayer().getTelefono());
                    dto.setTelegramUsername(reg.getPlayer().getTelegramUsername());
                    dto.setPosition(reg.getPosition());
                    dto.setWaitlistPosition(reg.getWaitlistPosition());
                    dto.setPairGroupId(reg.getMainPlayerId() != null ? reg.getMainPlayerId() : reg.getPlayer().getId());
                    dto.setAttended(reg.getAttended() != null ? reg.getAttended() : false);
                    dto.setParticipationConfirmed(reg.getParticipationConfirmed() != null ? reg.getParticipationConfirmed() : false);
                    dto.setPartnerRow(false);
                    dto.setMainRow(isMainPlayer);
                    dto.setDoubleRegistration(isDouble);
                    dto.setReserve(isReserve);
                    dto.setSolo(reg.getTournament().getModalidad() == Modalidad.DOBLES
                            && SoloRosterService.single(reg));
                    dto.setRegistrationStatus(reg.getStatus().name());
                    paymentMapper.participantSide(reg.getPlayer(), dto);
                    dto.setPlayerLevel(reg.getPlayer().getNivelJugador() == null ? "SIN_ESPECIFICAR" : reg.getPlayer().getNivelJugador().name());

                    // Платёж — без маркера PARTNER_PAYMENT (у каждого своя запись)
                    payments.stream()
                            .filter(p -> p.getRegistration().getId().equals(reg.getId()))
                            .filter(p -> isOwnPayment(p, reg))
                            .findFirst()
                            .ifPresentOrElse(p -> {
                                dto.setPaymentId(p.getId());
                                dto.setAmount(p.getAmount());
                                dto.setCurrency(p.getCurrency());
                                dto.setPaymentStatus(p.getStatus());
                                dto.setPaymentMethod(p.getPaymentMethod());
                                dto.setTransactionId(p.getTransactionId());
                                dto.setNotes(cleanNotes(p.getNotes()));
                                dto.setHasPayment(true);
                            }, () -> {
                                dto.setHasPayment(false);
                                dto.setCurrency(PairTermsService.accepted(reg) ? reg.getPairTermsCurrency() : "ARS");
                            });

                    result.add(dto);

                    // ── Виртуальная строка партнёра (только если партнёр НЕ в БД) ──
                    // Условие: главный игрок + партнёр не зарегистрирован (partner == null)
                    boolean partnerNotInDb = isMainPlayer
                            && isDouble
                            && reg.getPartner() == null
                            && reg.getPartnerFirstName() != null
                            && !reg.getPartnerFirstName().isBlank();

                    if (partnerNotInDb) {
                        PaymentManagementViewDto partnerDto = new PaymentManagementViewDto();
                        partnerDto.setRegistrationId(reg.getId()); // та же запись
                        partnerDto.setPairBookingId(reg.getPairBookingId());
                        partnerDto.setMainRegistrationId(reg.getId());
                        partnerDto.setPartnerRow(true);

                        String partnerName = reg.getPartnerFirstName()
                                + (reg.getPartnerLastName() != null
                                ? " " + reg.getPartnerLastName() : "");
                        partnerDto.setPlayerName(partnerName + " (compañero)");
                        partnerDto.setPlayerEmail(reg.getPartnerEmail());
                        partnerDto.setPartnerPhone(reg.getPartnerPhone());
                        partnerDto.setPartnerEmail(reg.getPartnerEmail());
                        partnerDto.setPosition(reg.getPosition());
                        partnerDto.setWaitlistPosition(reg.getWaitlistPosition());
                        partnerDto.setPairGroupId(reg.getPlayer().getId());
                        partnerDto.setAttended(Boolean.TRUE.equals(reg.getPartnerAttended()));
                        partnerDto.setParticipationConfirmed(false);
                        partnerDto.setReserve(isReserve);

                        // Платёж партнёра — с маркером PARTNER_PAYMENT
                        payments.stream()
                                .filter(p -> p.getRegistration().getId().equals(reg.getId()))
                            .filter(p -> isPaymentForBooking(p, reg))
                                .filter(p -> p.getNotes() != null
                                        && p.getNotes().startsWith(PARTNER_PAYMENT_MARKER))
                                .findFirst()
                                .ifPresentOrElse(p -> {
                                    partnerDto.setPaymentId(p.getId());
                                    partnerDto.setAmount(p.getAmount());
                                    partnerDto.setCurrency(p.getCurrency());
                                    partnerDto.setPaymentStatus(p.getStatus());
                                    partnerDto.setPaymentMethod(p.getPaymentMethod());
                                    partnerDto.setTransactionId(p.getTransactionId());
                                    partnerDto.setNotes(cleanNotes(p.getNotes()));
                                    partnerDto.setHasPayment(true);
                                }, () -> {
                                    partnerDto.setHasPayment(false);
                                    partnerDto.setCurrency("ARS");
                                });

                        result.add(partnerDto);
                    }
                });

        // Нормализация позиций: устраняет дубли из-за тестовых данных или race conditions.
        // Общая с TeamPlayoffService.resolveTeamNumberFromRegistration логика
        // (см. RegistrationPairPositions) — гарантирует, что teamNumber команды совпадает
        // с тем, что координатор реально видит здесь в колонке "Posición".
        Map<Long, Integer> groupToPos = RegistrationPairPositions.computeDisplayedPositions(registrations.stream().map(RegistrationSnapshotMapper::pairPosition).toList());
        for (PaymentManagementViewDto dto : result) {
            if (dto.getPairGroupId() != null) {
                Integer displayPos = groupToPos.get(dto.getPairGroupId());
                if (displayPos != null) {
                    dto.setPosition(displayPos);
                }
            }
        }

        return result;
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
    public void savePaymentManagementData(Long tournamentId,
                                          List<PaymentUpdateDto> updates,
                                          Long updatedBy) {
        log.info("Saving payment management data for tournament: {}", tournamentId);
        tournamentRepository.lockById(tournamentId);
        var presenceChanges = new HashSet<Long>();

        for (PaymentUpdateDto dto : updates) {
            TournamentRegistration registration = registrationRepository
                    .lockById(dto.getRegistrationId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Registration not found: " + dto.getRegistrationId()));
            if (!registration.getTournament().getId().equals(tournamentId)) {
                throw new ResourceNotFoundException("Registration not found: " + dto.getRegistrationId());
            }
            if (dto.getOriginalAttended() != null
                    && !Objects.equals(dto.getOriginalPairBookingId(), registration.getPairBookingId())) {
                throw new InvalidStateException("admin.payments.presence.stale");
            }
            resolveExistingPayment(dto, registration);
            boolean wasPresent = dto.isPartnerRow() ? Boolean.TRUE.equals(registration.getPartnerAttended())
                    : Boolean.TRUE.equals(registration.getAttended());
            boolean attended = dto.getOriginalAttended() != null
                    && dto.getOriginalAttended() == dto.isAttended() ? wasPresent : dto.isAttended();
            if (wasPresent != attended || attended) presenceChanges.add(registration.getId());

            // Посещение и подтверждение участия — для основной строки.
            // Партнёр, зарегистрированный в БД, всегда приходит в этом же updates своей
            // отдельной строкой (getPaymentManagementData отдаёт по dto на каждую активную
            // TournamentRegistration), поэтому attended на partnerReg здесь не копируется:
            // иначе строка партнёра, обработанная следом, затёрла бы только что отмеченное
            // значение своим. Значению из каждой строки формы доверяем независимо.
            if (!dto.isPartnerRow()) {
                registration.setAttended(attended);
                boolean confirmed = dto.getOriginalParticipationConfirmed() != null
                        && dto.getOriginalParticipationConfirmed() == dto.isParticipationConfirmed()
                        ? Boolean.TRUE.equals(registration.getParticipationConfirmed()) : dto.isParticipationConfirmed();
                registration.setParticipationConfirmed(confirmed);
                registrationRepository.save(registration);
            } else {
                registration.setPartnerAttended(attended);
                registrationRepository.save(registration);
            }

            // Для партнёра добавляем маркер в notes
            String notesValue = dto.isPartnerRow()
                    ? PARTNER_PAYMENT_MARKER
                    + (dto.getNotes() != null && !dto.getNotes().isBlank()
                    ? "|" + dto.getNotes() : "")
                    : dto.getNotes();

            if (dto.isHasPayment() && dto.getPaymentId() != null) {
                // Обновляем существующий платёж — всегда, даже если сумма 0
                Payment payment = paymentRepository.findById(dto.getPaymentId())
                        .orElseThrow(() -> new ResourceNotFoundException(
                                "Payment not found: " + dto.getPaymentId()));
                if (!payment.getRegistration().getId().equals(registration.getId()) || !isPaymentForBooking(payment, registration)) {
                    throw new ResourceNotFoundException("Payment not found: " + dto.getPaymentId());
                }

                if (dto.getAmount() != null) {
                    payment.setAmount(normalizeAmount(dto.getAmount()));
                }
                payment.setPaymentMethod(dto.getPaymentMethod());
                payment.setStatus(dto.getPaymentStatus() != null
                        ? dto.getPaymentStatus() : PaymentStatus.PAID);
                payment.setNotes(notesValue);

                if (dto.getCurrency() != null) {
                    payment.setCurrency(dto.getCurrency());
                }

                if (dto.getTransactionId() != null && !dto.getTransactionId().isBlank()) {
                    if (!dto.getTransactionId().equals(payment.getTransactionId())) {
                        paymentRepository.findByTransactionId(dto.getTransactionId())
                                .ifPresent(existing -> {
                                    if (!existing.getId().equals(payment.getId())) {
                                        throw new IllegalArgumentException(
                                                "El ID de transacción '" + dto.getTransactionId()
                                                        + "' ya está en uso");
                                    }
                                });
                    }
                    payment.setTransactionId(dto.getTransactionId());
                } else {
                    payment.setTransactionId(null);
                }

                if (dto.getPaymentStatus() == PaymentStatus.PAID
                        && payment.getPaymentDate() == null) {
                    payment.setPaymentDate(java.time.LocalDateTime.now());
                }

                paymentRepository.save(payment);
                log.info("Updated payment {} for registration {} (partnerRow={})",
                        payment.getId(), dto.getRegistrationId(), dto.isPartnerRow());

            } else {
                // Новый платёж создаём если заполнено хотя бы одно значимое поле
                boolean hasMeaningfulData =
                        (dto.getAmount() != null && dto.getAmount().compareTo(BigDecimal.ZERO) > 0)
                        || dto.getPaymentStatus() != null
                        || dto.getPaymentMethod() != null
                        || (dto.getNotes() != null && !dto.getNotes().isBlank())
                        || (dto.getTransactionId() != null && !dto.getTransactionId().isBlank());

                if (!hasMeaningfulData) {
                    log.debug("No meaningful data for registration {}, skipping new payment creation", dto.getRegistrationId());
                    continue;
                }

                // Создаём новый платёж
                Payment payment = Payment.builder()
                        .registration(registration)
                        .pairBookingId(registration.getPairBookingId())
                        .amount(normalizeAmount(dto.getAmount()))
                        .currency(dto.getCurrency() != null ? dto.getCurrency() : "ARS")
                        .status(dto.getPaymentStatus() != null
                                ? dto.getPaymentStatus() : PaymentStatus.PAID)
                        .paymentMethod(dto.getPaymentMethod())
                        .notes(notesValue)
                        .createdBy(updatedBy)
                        .build();

                if (dto.getTransactionId() != null && !dto.getTransactionId().isBlank()) {
                    paymentRepository.findByTransactionId(dto.getTransactionId())
                            .ifPresent(existing -> {
                                throw new IllegalArgumentException(
                                        "El ID de transacción '" + dto.getTransactionId()
                                                + "' ya está en uso");
                            });
                    payment.setTransactionId(dto.getTransactionId());
                }

                if (payment.getStatus() == PaymentStatus.PAID) {
                    payment.setPaymentDate(java.time.LocalDateTime.now());
                }

                paymentRepository.save(payment);
                log.info("Created payment for registration {} (partnerRow={})",
                        dto.getRegistrationId(), dto.isPartnerRow());
            }

        }
        // Обновляем готовность команд после сохранения всех индивидуальных строк.
        teamPlayoffService.syncPaymentStatusForTournament(tournamentId, presenceChanges);
    }

    static boolean isOwnPayment(Payment payment, TournamentRegistration registration) {
        return isOwnPayment(payment.getPairBookingId(), payment.getNotes(), registration.getPairBookingId());
    }

    static boolean isOwnPayment(UUID paymentBookingId, String notes, UUID registrationBookingId) {
        return java.util.Objects.equals(paymentBookingId, registrationBookingId)
                && (notes == null || !notes.startsWith(PARTNER_PAYMENT_MARKER));
    }

    private static boolean isPaymentForBooking(Payment payment, TournamentRegistration registration) {
        return java.util.Objects.equals(payment.getPairBookingId(), registration.getPairBookingId());
    }

    private void resolveExistingPayment(PaymentUpdateDto dto, TournamentRegistration registration) {
        if (dto.isHasPayment() && dto.getPaymentId() != null) {
            return;
        }
        paymentRepository.findByRegistrationId(dto.getRegistrationId()).stream()
                .filter(payment -> isPaymentForBooking(payment, registration))
                .filter(payment -> Boolean.TRUE.equals(payment.getIsActive()))
                .filter(payment -> (payment.getNotes() != null && payment.getNotes().startsWith(PARTNER_PAYMENT_MARKER)) == dto.isPartnerRow())
                .findFirst().ifPresent(payment -> {
                    dto.setPaymentId(payment.getId());
                    dto.setHasPayment(true);
                });
    }

    // Округляет сумму до scale=2 и проверяет что не превышает лимит колонки NUMERIC(10,2)
    private BigDecimal normalizeAmount(BigDecimal amount) {
        if (amount == null) return BigDecimal.ZERO;
        BigDecimal scaled = amount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal max = new BigDecimal("99999999.99");
        if (scaled.compareTo(max) > 0) {
            log.warn("Amount {} exceeds column max {}, capping", scaled, max);
            return max;
        }
        return scaled;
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
