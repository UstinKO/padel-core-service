package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerContacts;
import com.padle.core.application.identity.PlayerIdentity;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.PairRegistration;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.PairReplacementNotices;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.registration.PartnerActionTokens;
import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.padelcoreservice.util.AfterCommit;
import com.padle.core.padelcoreservice.annotation.Counted;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.annotation.TrackErrors;
import com.padle.core.padelcoreservice.dto.LookingForPartnerDto;
import com.padle.core.padelcoreservice.dto.PartnerRegistrationDto;
import com.padle.core.padelcoreservice.dto.ReserveCancelPreviewDto;
import com.padle.core.padelcoreservice.dto.SoloDoubleRegistrationDto;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.exception.PlayerLevelRequiredException;
import com.padle.core.padelcoreservice.exception.PairRegistrationException;
import com.padle.core.padelcoreservice.exception.TournamentRegistrationException;
import com.padle.core.padelcoreservice.mapper.TournamentRegistrationMapper;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.PairProposalResponses;
import com.padle.core.application.registration.PairProposalResponses.Response;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
import com.padle.core.padelcoreservice.service.cancellation.CancellationContext;
import com.padle.core.application.registration.CancellationHistory.Candidate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.Locale;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Slf4j
public class DoubleTournamentRegistrationService {

    private final RegistrationCancellationService cancellations;
    private final PlayerProfiles players;
    private final PlayerContacts contacts;
    private final PairRegistrations pairs;
    private final TournamentRegistrations registrations;
    private final TournamentRegistrationMapper registrationMapper;
    private final TournamentNotificationService notificationService;
    private final EmailService emailService;
    private final TournamentCardStore tournaments;
    private final PairTermsService pairTerms;
    private final ParticipationRequests participationRequests;
    private final PairProposalResponses proposalResponses;
    private final PairReplacementNotices replacementNotices;
    private final MessageSource messageSource;
    private final TournamentService tournamentService;
    private final InternalClubReadPort clubReads;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    @Value("${app.admin-email:eugene.g.work@gmail.com}")
    private String adminEmail;

    private static final int TOKEN_EXPIRY_HOURS = 48;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Timed(
            name = "double.registration.time",
            description = "Time taken to register a pair for tournament",
            percentiles = true,
            tags = {"service=double", "operation=register"}
    )
    @Counted(
            name = "double.registration.attempts",
            description = "Total double registration attempts",
            tags = {"operation=register"}
    )
    @TrackErrors(
            name = "double.registration.errors",
            exceptions = {TournamentRegistrationException.class}
    )
    @Transactional
    public TournamentRegistrationDto registerForDoubleTournament(
            TournamentDto tournamentDto,
            Long mainPlayerId,
            PartnerRegistrationDto partnerDto) {

        Long tournamentId = tournamentDto.getId();
        log.info("Регистрация пары: tournamentId={}, mainPlayerId={}", tournamentId, mainPlayerId);
        TournamentCard locked = tournaments.lock(tournamentId)
                .orElseThrow(() -> new PairRegistrationException(PairRegistrationException.Reason.TOURNAMENT_NOT_FOUND, "Torneo no encontrado"));
        tournamentDto.setCupoMax(locked.fields().cupoMax());
        tournamentDto.setEstado(locked.fields().estado());

        if (tournamentDto.getModalidad() != Modalidad.DOBLES) {
            throw new PairRegistrationException(PairRegistrationException.Reason.NOT_DOUBLES, "Este no es un torneo de dobles");
        }

        if (tournamentDto.getEstado() != TournamentStatus.REGISTRO_ABIERTO) {
            throw new PairRegistrationException(PairRegistrationException.Reason.REGISTRATION_CLOSED, "El registro para este torneo no está abierto");
        }

        PairTermsService.Offer offer = pairTerms.validateNewBooking(tournamentDto.getId(), partnerDto.getPairTermsToken());
        Profile mainPlayer = players.findById(mainPlayerId)
                .orElseThrow(() -> new PairRegistrationException(PairRegistrationException.Reason.PLAYER_NOT_FOUND, "Jugador principal no encontrado"));

        // Правило "±1 ступень" для самостоятельной регистрации
        TournamentType tipo = tournamentDto.getTipo();
        Nivel categoriaNivel = Nivel.parseOrNull(tournamentDto.getCategoriaNivel());
        try {
            TournamentLevelPolicy.assertEligible(tipo, categoriaNivel, mainPlayer.nivelJugador(),
                    messageSource, LocaleContextHolder.getLocale());
        } catch (PlayerLevelRequiredException e) {
            throw e;
        } catch (TournamentRegistrationException e) {
            throw new PairRegistrationException(PairRegistrationException.Reason.PLAYER_LEVEL_MISMATCH, e.getMessage());
        }

        checkManualPartnerIsNotSelf(partnerDto, mainPlayer);

        // Проверяем, не зарегистрирован ли уже главный игрок на ЭТОТ турнир
        checkPlayerNotRegisteredInThisTournament(tournamentDto.getId(), mainPlayerId);

        Optional<Profile> existingPartner = findRegistrationPartner(partnerDto);

        // Партнёр с уже существующим аккаунтом подтверждается сразу (см.
        // registerWithExistingPartner — оба CONFIRMED/WAITLIST без отдельного шага
        // подтверждения), это тоже момент его самостоятельного согласия на регистрацию.
        // Партнёр без аккаунта (registerWithNewPartner) создаётся позже с SIN_ESPECIFICAR —
        // его уровень на этом шаге проверить невозможно.
        existingPartner.ifPresent(partner -> {
            if (Objects.equals(mainPlayerId, partner.id())) {
                throw new PairRegistrationException(PairRegistrationException.Reason.SELF_PARTNER);
            }
            checkPlayerNotRegisteredInThisTournament(tournamentId, partner.id(), true);
            checkPartnerLevel(tipo, categoriaNivel, partner);
        });

        // Освободившееся место сначала предлагаем уже ожидающим готовым парам.
        tournamentService.processWaitlistForTournament(tournamentId);

        var registration = existingPartner.map(partner ->
                        registerWithExistingPartner(locked, tournamentDto, mainPlayer, partner, offer))
                .orElseGet(() -> registerWithNewPartner(locked, tournamentDto, mainPlayer, partnerDto, offer));

        return registrationMapper.toDto(registration.view());
    }

    /**
     * Определяем статус для пары по свободным местам
     */
    @Timed(
            name = "double.registration.status.determine",
            description = "Determine registration status for pair",
            tags = {"service=double", "operation=determineStatus"}
    )
    private RegistrationStatus determineRegistrationStatusForPair(TournamentDto tournamentDto) {
        // ИСПРАВЛЕНО: используем countConfirmedPairs вместо countUniquePairs
        long confirmedPairs = tournaments.occupiedPairCount(tournamentDto.getId());

        int availableSpots = tournamentDto.getCupoMax() - (int) confirmedPairs;

        log.debug("Determining status for pair - Confirmed pairs: {}, Available: {}", confirmedPairs, availableSpots);

        if (availableSpots > 0) {
            return RegistrationStatus.CONFIRMED;
        } else {
            return RegistrationStatus.WAITLIST;
        }
    }

    @Timed(
            name = "double.registration.position.calculate",
            description = "Calculate position for pair",
            tags = {"service=double", "operation=calculatePosition"}
    )
    private int calculatePosition(TournamentDto tournamentDto, RegistrationStatus status) {
        if (status == RegistrationStatus.CONFIRMED) {
            // Для CONFIRMED позиция - это количество подтвержденных пар + 1
            long confirmedPairs = tournaments.occupiedPairCount(tournamentDto.getId());
            return (int) confirmedPairs + 1;
        } else {
            // Для WAITLIST позиция - максимальная позиция в листе ожидания + 1
            return registrations.nextWaitlistPosition(tournamentDto.getId());
        }
    }

    private Optional<Profile> findRegistrationPartner(PartnerRegistrationDto partnerDto) {
        Optional<Profile> partner = findPartner(partnerDto);
        if (partnerDto.getExistingUserId() == null) {
            return partner;
        }
        return Optional.of(partner.filter(Profile::activo)
                .orElseThrow(() -> new PairRegistrationException(PairRegistrationException.Reason.PARTNER_NOT_FOUND)));
    }

    private void checkManualPartnerIsNotSelf(PartnerRegistrationDto partner, Profile player) {
        if (partner.getExistingUserId() != null) {
            return;
        }
        boolean sameEmail = partner.getEmail() != null && !partner.getEmail().isBlank()
                && partner.getEmail().trim().equalsIgnoreCase(player.email());
        boolean samePhone = partner.getTelefono() != null && !partner.getTelefono().isBlank()
                && player.telefono() != null && partner.getTelefono().trim().equals(player.telefono().trim());
        if (sameEmail || samePhone) {
            throw new PairRegistrationException(PairRegistrationException.Reason.SELF_PARTNER);
        }
    }

    private void checkPartnerLevel(TournamentType type, Nivel category, Profile partner) {
        switch (TournamentLevelPolicy.evaluate(type, category, partner.nivelJugador()).verdict()) {
            case INVALID_CATEGORY -> throw new TournamentRegistrationException(
                    messageSource.getMessage("tournament.register.category_required", null, LocaleContextHolder.getLocale()));
            case LEVEL_REQUIRED -> throw new PairRegistrationException(PairRegistrationException.Reason.PARTNER_LEVEL_REQUIRED);
            case LEVEL_MISMATCH -> throw new PairRegistrationException(PairRegistrationException.Reason.PARTNER_LEVEL_MISMATCH);
            case ALLOWED -> { }
        }
    }

    private Optional<Profile> findPartner(PartnerRegistrationDto partnerDto) {
        if (partnerDto.getExistingUserId() != null) {
            return players.findById(partnerDto.getExistingUserId());
        }
        return findPartnerByContact(partnerDto);
    }

    /**
     * Решает «переиспользовать существующего игрока как партнёра или создать нового»:
     * email → телефон (нормализованный) → Telegram (нормализованный). Захватывает
     * {@link #acquireDuplicateGuardLocks} до проверки, чтобы последующее создание партнёра
     * (в вызывающем методе, в той же транзакции) было атомарно с этой проверкой.
     */
    private Optional<Profile> findPartnerByContact(PartnerRegistrationDto partnerDto) {
        acquireDuplicateGuardLocks(partnerDto.getTelefono(), partnerDto.getTelegramUsername());

        if (partnerDto.getEmail() != null && !partnerDto.getEmail().isEmpty()) {
            Optional<Profile> byEmail = players.findByEmail(partnerDto.getEmail());
            if (byEmail.isPresent()) {
                return byEmail;
            }
        }

        return findByNormalizedContact(partnerDto.getTelefono(), partnerDto.getTelegramUsername());
    }

    /**
     * Общая проверка по нормализованному телефону/Telegram, без email — используется
     * и из {@link #findPartnerByContact} (после проверки email), и из легаси-пути
     * {@link #confirmPartnerRegistration}, у которого нет email-приоритета.
     */
    private Optional<Profile> findByNormalizedContact(String telefono, String telegramUsername) {
        Optional<Profile> byPhone = normalizePhoneDigits(telefono)
                .flatMap(contacts::findByNormalizedTelefono);
        if (byPhone.isPresent()) {
            return byPhone;
        }

        return normalizeTelegramHandle(telegramUsername)
                .flatMap(contacts::findByNormalizedTelegramUsername);
    }

    /**
     * {@code pg_advisory_xact_lock} по нормализованным значениям — снимается автоматически
     * в конце транзакции вызывающего публичного метода (все точки входа, создающие партнёра,
     * уже {@code @Transactional}). Ключи захватываются в сортированном порядке, чтобы два
     * параллельных запроса с перекрёстными телефоном/Telegram не могли создать дедлок.
     */
    private void acquireDuplicateGuardLocks(String telefono, String telegramUsername) {
        Stream.of(
                        normalizePhoneDigits(telefono).map(digits -> "partner-phone:" + digits),
                        normalizeTelegramHandle(telegramUsername).map(handle -> "partner-telegram:" + handle))
                .flatMap(Optional::stream)
                .sorted()
                .forEach(contacts::acquireContactLock);
    }

    /**
     * Последние 10 цифр телефона без разделителей — тот же приём, что
     * {@code PlayerService.extractPhoneDigits} и {@code PlayerDuplicatesAuditService.normalizedPhone}.
     * Отдельная копия, т.к. исходный метод приватен в {@code PlayerService} и возвращает
     * {@code ""} вместо {@code null} для короткого ввода — другой контракт (тот предназначен
     * для LIKE-поиска с минимальной длиной, этот — для точного сравнения без порога).
     */
    private static final int NATIONAL_PHONE_DIGITS = 10;

    private static Optional<String> normalizePhoneDigits(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String digits = raw.replaceAll("\\D", "");
        if (digits.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(digits.length() > NATIONAL_PHONE_DIGITS
                ? digits.substring(digits.length() - NATIONAL_PHONE_DIGITS)
                : digits);
    }

    /** Без учёта регистра и лидирующего '@' — как поиск подсказок партнёра. */
    private static Optional<String> normalizeTelegramHandle(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(raw.trim().replace("@", "").toLowerCase(Locale.ROOT));
    }

    /**
     * Telegram-юзернейм партнёра всегда хранится с лидирующим '@' — как делает
     * {@code PlayerContactController.updateContact} при самостоятельном обновлении контакта.
     * Иначе у одного человека могли бы быть разные по формату значения в зависимости от того,
     * как создан аккаунт, что мешает и уникальному индексу ({@code idx_player_telegram_username_unique}),
     * и точному сравнению. Возвращает {@code null} при отсутствии значения — через
     * {@link Optional#orElse} на единственной точке вызова (поле builder'а гостевого аккаунта,
     * которое и так принимает {@code null}).
     */
    private static String formatTelegramForStorage(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.startsWith("@") ? trimmed : "@" + trimmed;
    }

    @Timed(
            name = "double.registration.existing.partner",
            description = "Register with existing partner",
            tags = {"service=double", "operation=registerExisting"}
    )
    private PairRegistration registerWithExistingPartner(
            TournamentCard event, TournamentDto tournamentDto,
            Profile mainPlayer,
            Profile partner,
            PairTermsService.Offer offer) {

        log.info("Registering with existing partner: partnerId={}", partner.id());
        RegistrationStatus status = determineRegistrationStatusForPair(tournamentDto);
        int position = calculatePosition(tournamentDto, status);
        UUID pairBookingId = UUID.randomUUID();
        LocalDateTime bookedAt = LocalDateTime.now();

        // Создаем регистрацию для основного игрока
        PairRegistration mainRegistration = PairRegistration.builder()
                .tournament(event)
                .player(mainPlayer)
                .partner(partner)
                .registrationDate(bookedAt)
                .queuedAt(bookedAt)
                .isActive(true)
                .isDoubleRegistration(true)
                .mainPlayerId(mainPlayer.id())
                .pairBookingId(pairBookingId)
                .pairBookedBy(mainPlayer.id())
                .partnerFirstName(partner.nombre())
                .partnerLastName(partner.apellido())
                .partnerPhone(partner.telefono())
                .partnerEmail(partner.email())
                .partnerTelegram(partner.telegramUsername())
                .status(status)
                .position(status == RegistrationStatus.CONFIRMED ? position : null)
                .waitlistPosition(status == RegistrationStatus.WAITLIST ? position : null)
                .build();

        // Создаем регистрацию для партнера
        PairRegistration partnerRegistration = PairRegistration.builder()
                .tournament(event)
                .player(partner)
                .partner(mainPlayer)
                .registrationDate(bookedAt)
                .queuedAt(bookedAt)
                .isActive(true)
                .isDoubleRegistration(true)
                .mainPlayerId(mainPlayer.id())
                .pairBookingId(pairBookingId)
                .pairBookedBy(mainPlayer.id())
                .partnerFirstName(mainPlayer.nombre())
                .partnerLastName(mainPlayer.apellido())
                .partnerPhone(mainPlayer.telefono())
                .partnerEmail(mainPlayer.email())
                .partnerTelegram(mainPlayer.telegramUsername())
                .status(status)
                .position(status == RegistrationStatus.CONFIRMED ? position : null)
                .waitlistPosition(status == RegistrationStatus.WAITLIST ? position : null)
                .build();

        if (offer != null) {
            LocalDateTime acceptedAt = PairTermsService.now();
            recordAcceptance(mainRegistration, offer, mainPlayer.id(), acceptedAt);
            recordAcceptance(partnerRegistration, offer, mainPlayer.id(), acceptedAt);
        }
        // Сохраняем обе регистрации
        pairs.saveOrReactivate(partnerRegistration);
        PairRegistration savedMainRegistration = pairs.saveOrReactivate(mainRegistration);

        if (partner.isGuestAccount()) {
            notificationService.sendGuestRegistrationStatus(partnerRegistration.view(), tournamentDto.getNombre(), status);
        }
        if (offer != null) {
            notificationService.sendPairTermsNotice(partner, offer, tournamentDto.getClubId(), status);
            notificationService.sendPairTermsNotice(mainPlayer, offer, tournamentDto.getClubId(), status);
        } else {
            notificationService.sendRegistrationStatusEmail(partner, tournamentDto, status, position);
            notificationService.sendRegistrationStatusEmail(mainPlayer, tournamentDto, status, position);
        }
        return savedMainRegistration;
    }

    @Timed(
            name = "double.registration.new.partner",
            description = "Register with new partner",
            tags = {"service=double", "operation=registerNew"}
    )
    private PairRegistration registerWithNewPartner(
            TournamentCard event, TournamentDto tournamentDto,
            Profile mainPlayer,
            PartnerRegistrationDto partnerDto,
            PairTermsService.Offer offer) {

        // Пара, с которой игрок уже договорился сам, регистрируется сразу — без ожидания
        // email-подтверждения от партнёра или действия координатора. Создаём аккаунт партнёра
        // немедленно и доверяем дальше тому же коду, что и для уже существующего партнёра
        // (статус/место по текущей заполненности турнира).
        // Проверка дубля по телефону/Telegram (нормализованная, с защитой от гонки параллельных
        // запросов) уже выполнена в findPartnerByContact — этот метод вызывается только когда
        // там не нашли совпадение, под тем же локом (снимается в конце транзакции вызывающего
        // registerForDoubleTournament). Повторная проверка здесь была бы мёртвым кодом.
        Profile savedPartner = players.createUnconfirmed(createPlayerFromPartnerData(partnerDto));

        return registerWithExistingPartner(event, tournamentDto, mainPlayer, savedPartner, offer);
    }

    /**
     * Создаёт аккаунт партнёра из контактных данных, указанных регистрирующим игроком —
     * используется и для немедленной регистрации, и (легаси-путь) при подтверждении по токену
     * в {@link #confirmPartnerRegistration}.
     */
    private PlayerProfiles.NewPlayer createPlayerFromPartnerData(PartnerRegistrationDto partnerDto) {
        return buildGuestPartnerAccount(partnerDto.getNombre(), partnerDto.getApellido(),
                partnerDto.getTelefono(), partnerDto.getEmail(), partnerDto.getTelegramUsername());
    }

    /**
     * Email у партнёра не обязателен (контакт — телефон и/или Telegram), но
     * {@code player_padel_db.email}/{@code password_hash} — NOT NULL в БД, поэтому для партнёра
     * без email генерируется адрес в гостевом формате ({@link PlayerIdentity#isGuestEmail})
     * и случайный пароль, который партнёр не узнаёт
     * (как и остальные гостевые аккаунты — учётка не предназначена для входа).
     */
    private PlayerProfiles.NewPlayer buildGuestPartnerAccount(
            String nombre, String apellido, String telefono, String email, String telegramUsername) {
        String resolvedEmail = (email != null && !email.isBlank())
                ? email
                : "guest." + UUID.randomUUID() + "@1padel.guest";

        return new PlayerProfiles.NewPlayer(nombre, apellido, resolvedEmail, telefono,
                formatTelegramForStorage(telegramUsername), Nivel.SIN_ESPECIFICAR, "es", null,
                passwordEncoder.encode(generateGuestPassword()), null, false, null, null);
    }

    private String generateGuestPassword() {
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    @Timed(
            name = "double.registration.confirm.time",
            description = "Time taken to confirm partner registration",
            tags = {"service=double", "operation=confirm"}
    )
    @Counted(
            name = "double.registration.confirm.attempts",
            description = "Partner confirmation attempts",
            tags = {"operation=confirm"}
    )
    @TrackErrors(
            name = "double.registration.confirm.errors",
            exceptions = {TournamentRegistrationException.class}
    )
    @Transactional
    public TournamentRegistrationDto confirmPartnerRegistration(String token) {
        lockTournamentForPairToken(token);
        log.info("Подтверждение регистрации партнёра");

        PairRegistration registration = pairs
                .byInvitation(token)
                .orElseThrow(() -> new TournamentRegistrationException("Token inválido o expirado"));

        if (registration.getPartnerTokenExpiry().isBefore(LocalDateTime.now())) {
            registration.setStatus(RegistrationStatus.WAITLIST);
            registration.setPartnerRegistrationToken(null);
            registration.setPartnerTokenExpiry(null);
            pairs.save(registration);
            throw new TournamentRegistrationException("El enlace ha expirado");
        }

        // Нормализованная проверка телефона/Telegram под локом на случай гонки — см.
        // acquireDuplicateGuardLocks/findByNormalizedContact. Этот легаси-путь (в отличие от
        // findPartnerByContact) не переиспользует найденного игрока — токен привязан
        // к конкретной заявке, владелец токена не меняется.
        acquireDuplicateGuardLocks(registration.getPartnerPhone(), registration.getPartnerTelegram());
        if (findByNormalizedContact(registration.getPartnerPhone(), registration.getPartnerTelegram()).isPresent()) {
            throw new TournamentRegistrationException("Este número de teléfono o Telegram ya está registrado");
        }

        var newPartner = buildGuestPartnerAccount(
                registration.getPartnerFirstName(), registration.getPartnerLastName(),
                registration.getPartnerPhone(), registration.getPartnerEmail(), registration.getPartnerTelegram());

        Profile savedPartner = players.createUnconfirmed(newPartner);

        TournamentCard tournament = registration.getTournament();

        // Для исторического приглашения очередь начинается с момента, когда пара стала готовой.
        LocalDateTime queuedAt = LocalDateTime.now();
        registration.setQueuedAt(queuedAt);
        int waitlistPosition = registrations.nextWaitlistPosition(tournament.id());

        registration.setStatus(RegistrationStatus.WAITLIST);
        registration.setWaitlistPosition(waitlistPosition);
        registration.setPosition(null);
        registration.setPartner(savedPartner);
        registration.setPartnerRegistrationToken(null);
        registration.setPartnerTokenExpiry(null);

        // Создаем регистрацию для партнера
        PairRegistration partnerRegistration = PairRegistration.builder()
                .tournament(tournament)
                .player(savedPartner)
                .partner(registration.getPlayer())
                .registrationDate(queuedAt)
                .queuedAt(queuedAt)
                .isActive(true)
                .isDoubleRegistration(true)
                .mainPlayerId(registration.getMainPlayerId())
                .pairBookingId(registration.getPairBookingId())
                .pairBookedBy(registration.getPairBookedBy())
                .status(RegistrationStatus.WAITLIST)
                .waitlistPosition(waitlistPosition)
                .partnerFirstName(registration.getPlayer().nombre())
                .partnerLastName(registration.getPlayer().apellido())
                .partnerPhone(registration.getPlayer().telefono())
                .partnerEmail(registration.getPlayer().email())
                .partnerTelegram(registration.getPlayer().telegramUsername())
                .build();

        PairRegistration savedPartnerRegistration = pairs.save(partnerRegistration);
        PairRegistration savedRegistration = pairs.save(registration);

        tournamentService.processWaitlistForTournament(tournament.id());

        PairRegistration refreshedRegistration = pairs.find(savedRegistration.getId())
                .orElse(savedRegistration);
        PairRegistration refreshedPartnerRegistration = pairs
                .find(savedPartnerRegistration.getId()).orElse(savedPartnerRegistration);

        if (refreshedRegistration.getStatus() == RegistrationStatus.WAITLIST) {
            notifyPair(refreshedRegistration, refreshedPartnerRegistration);
        }

        return registrationMapper.toDto(refreshedRegistration.view());
    }

    @Timed(
            name = "double.registration.replace.time",
            description = "Time taken to replace player in pair",
            percentiles = true,
            tags = {"service=double", "operation=replace"}
    )
    @Counted(
            name = "double.registration.replace.attempts",
            description = "Player replacement attempts",
            tags = {"operation=replace"}
    )
    @TrackErrors(
            name = "double.registration.replace.errors",
            exceptions = {TournamentRegistrationException.class}
    )
    @Transactional
    public TournamentRegistrationDto replacePlayerInPair(
            TournamentDto tournamentDto,
            Long oldPlayerId,
            PartnerRegistrationDto newPlayerDto,
            String reason) {

        log.info("Replacing player {} in tournament {} with new player", oldPlayerId, tournamentDto.getId());

        var locked = tournaments.lock(tournamentDto.getId())
                .orElseThrow(() -> new TournamentRegistrationException("Torneo no encontrado"));
        if (!pairTerms.isCancellable(locked)) {
            throw new TournamentRegistrationException("No se puede reemplazar al jugador después del inicio");
        }
        // Находим регистрацию старого игрока
        PairRegistration oldPlayerReg = pairs
                .forPlayer(tournamentDto.getId(), oldPlayerId)
                .orElseThrow(() -> new TournamentRegistrationException("Registro no encontrado"));

        // Проверяем, что это парный турнир
        if (!Boolean.TRUE.equals(oldPlayerReg.getIsActive()) || !Boolean.TRUE.equals(oldPlayerReg.getIsDoubleRegistration())) {
            throw new TournamentRegistrationException("Esta no es una registración de pareja");
        }

        var remainingPartner = Optional.ofNullable(oldPlayerReg.getPartner())
                .or(() -> findLegacyPartnerInRoster(oldPlayerReg, tournamentDto.getId(), oldPlayerId))
                .or(() -> findLegacyPartnerByContact(oldPlayerReg))
                .orElseThrow(() -> new TournamentRegistrationException("No se pudo encontrar al compañero"));

        var partnerReg = pairs.forPlayer(tournamentDto.getId(), remainingPartner.id())
                .filter(row -> Boolean.TRUE.equals(row.getIsActive())
                        && java.util.Objects.equals(row.getPairBookingId(), oldPlayerReg.getPairBookingId()))
                .orElseThrow(() -> new TournamentRegistrationException("Registro del compañero no encontrado"));
        return registrationMapper.toDto(applyPairReplacement(tournamentDto, oldPlayerReg, partnerReg, newPlayerDto, reason, oldPlayerId).view());
    }

    private Optional<Profile> findLegacyPartnerInRoster(PairRegistration row, Long tournamentId, Long playerId) {
        if (row.getMainPlayerId() == null) {
            return Optional.empty();
        }
        return pairs.roster(tournamentId).stream()
                .filter(candidate -> Boolean.TRUE.equals(candidate.getIsActive()) && !candidate.getId().equals(row.getId()))
                .filter(candidate -> Objects.equals(row.getMainPlayerId(), candidate.getMainPlayerId())
                        || Optional.ofNullable(candidate.getPartner()).map(Profile::id).filter(playerId::equals).isPresent()
                        || matchesLegacyPartnerContact(row, candidate.getPlayer()))
                .map(PairRegistration::getPlayer)
                .findFirst();
    }

    private boolean matchesLegacyPartnerContact(PairRegistration row, Profile player) {
        return row.getPartnerFirstName() != null && row.getPartnerFirstName().equals(player.nombre())
                && row.getPartnerPhone() != null && row.getPartnerPhone().equals(player.telefono());
    }

    private Optional<Profile> findLegacyPartnerByContact(PairRegistration row) {
        if (row.getPartnerFirstName() == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(row.getPartnerPhone()).flatMap(contacts::findByTelefono)
                .or(() -> Optional.ofNullable(row.getPartnerEmail()).flatMap(players::findByEmail));
    }

    @Transactional(readOnly = true)
    public boolean canReplaceCurrentPartner(Long tournamentId, Long bookerId) {
        return pairs.forPlayer(tournamentId, bookerId)
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()))
                .filter(row -> canReplaceCurrentPartner(row, bookerId)).isPresent();
    }

    @Transactional
    public void replaceCurrentPartner(TournamentDto tournamentDto, Long bookerId, Long expectedPartnerId,
                                      PartnerRegistrationDto candidate) {
        Long tournamentId = tournamentDto.getId();
        tournaments.lock(tournamentId)
                .orElseThrow(() -> new TournamentRegistrationException("Torneo no encontrado"));
        var booker = pairs.forPlayer(tournamentId, bookerId)
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()))
                .filter(row -> canReplaceCurrentPartner(row, bookerId))
                .filter(row -> row.getPartner().id().equals(expectedPartnerId))
                .orElseThrow(() -> new TournamentRegistrationException("La pareja cambió o no se puede reemplazar"));
        var oldPartner = pairs.forPlayer(tournamentId, expectedPartnerId)
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()))
                .filter(row -> Boolean.TRUE.equals(row.getIsDoubleRegistration()) && row.getStatus() == booker.getStatus())
                .filter(row -> row.getPartner() != null && row.getPartner().id().equals(bookerId))
                .filter(row -> java.util.Objects.equals(row.getPairBookingId(), booker.getPairBookingId()))
                .orElseThrow(() -> new TournamentRegistrationException("La pareja cambió o no se puede reemplazar"));

        var replacement = applyPairReplacement(tournamentDto, oldPartner, booker, candidate, "PARTNER_REPLACED_BY_BOOKER", bookerId);
        var notice = replacementNotices.record(new PairReplacementNotices.NewNotice(
                oldPartner.getPlayer().id(), tournamentId, tournamentDto.getNombre(),
                booker.getPlayer().getNombreCompleto(), replacement.getPlayer().getNombreCompleto()));
        notificationService.sendPartnerReplacedNotice(oldPartner.getPlayer(), notice);
    }

    private boolean canReplaceCurrentPartner(PairRegistration row, Long bookerId) {
        return bookerId.equals(row.getPairBookedBy())
                && row.getPartner() != null
                && Boolean.TRUE.equals(row.getIsDoubleRegistration())
                && row.getTournament().fields().tipo() == TournamentType.AMERICANO_TEAMS
                && pairTerms.isCancellable(row.getTournament())
                && (row.getStatus() == RegistrationStatus.CONFIRMED || row.getStatus() == RegistrationStatus.WAITLIST);
    }

    private PairRegistration applyPairReplacement(TournamentDto tournamentDto, PairRegistration oldPlayerReg,
                                                        PairRegistration partnerReg, PartnerRegistrationDto newPlayerDto,
                                                        String reason, Long actorId) {
        Profile remainingPartner = partnerReg.getPlayer();
        Long oldPlayerId = oldPlayerReg.getPlayer().id();
        RegistrationStatus previousStatus = oldPlayerReg.getStatus();
        // Проверяем, существует ли новый игрок в системе
        Optional<Profile> existingNewPlayer = findPartner(newPlayerDto);
        if (newPlayerDto.getExistingUserId() != null
                && existingNewPlayer.filter(Profile::activo).isEmpty()) {
            throw new TournamentRegistrationException("No se encontró al jugador elegido");
        }

        // Игрок без аккаунта регистрируется сразу же, как и уже существующий —
        // без ожидания email-подтверждения (см. registerWithNewPartner).
        Profile newPlayer;
        if (existingNewPlayer.isPresent()) {
            newPlayer = existingNewPlayer.orElseThrow();
            if (newPlayer.id().equals(oldPlayerId)) {
                throw new TournamentRegistrationException("El reemplazo debe ser otro jugador");
            }
            log.info("New player already exists: {}", newPlayer.id());
            checkPlayerNotRegisteredInThisTournament(tournamentDto.getId(), newPlayer.id(), true);
        } else {
            log.info("Creating new partner account directly (instant, no invitation wait): {} {}",
                    newPlayerDto.getNombre(), newPlayerDto.getApellido());
            // Проверка дубля (нормализованная, под локом) уже выполнена выше, в
            // findPartnerByContact — см. комментарий в registerWithNewPartner.
            newPlayer = players.createUnconfirmed(createPlayerFromPartnerData(newPlayerDto));
        }

        // Сохраняем историю отмены и платежей прежнего участника.
        cancellations.cancel(List.of(Candidate.from(oldPlayerReg.view())), CancellationContext.replacement(actorId), reason);

        // Создаем регистрацию для нового игрока
        PairRegistration newRegistration = PairRegistration.builder()
                .tournament(oldPlayerReg.getTournament())
                .player(newPlayer)
                .partner(remainingPartner)
                .registrationDate(LocalDateTime.now())
                .queuedAt(partnerReg.queueTime())
                .isActive(true)
                .isDoubleRegistration(true)
                .mainPlayerId(remainingPartner.id())
                .pairBookingId(oldPlayerReg.getPairBookingId())
                .pairBookedBy(oldPlayerReg.getPairBookedBy())
                .partnerFirstName(remainingPartner.nombre())
                .partnerLastName(remainingPartner.apellido())
                .partnerPhone(remainingPartner.telefono())
                .partnerEmail(remainingPartner.email())
                .partnerTelegram(remainingPartner.telegramUsername())
                .status(previousStatus)
                .position(oldPlayerReg.getPosition())
                .waitlistPosition(oldPlayerReg.getWaitlistPosition())
                .build();

        newRegistration.setTerms(oldPlayerReg.getTerms());
        partnerReg.setPartner(newPlayer);
        partnerReg.setMainPlayerId(remainingPartner.id());
        partnerReg.setPartnerFirstName(newPlayer.nombre());
        partnerReg.setPartnerLastName(newPlayer.apellido());
        partnerReg.setPartnerPhone(newPlayer.telefono());
        partnerReg.setPartnerEmail(newPlayer.email());
        partnerReg.setPartnerTelegram(newPlayer.telegramUsername());
        pairs.save(partnerReg);

        PairRegistration savedRegistration = pairs.saveOrReactivate(newRegistration);
        if (savedRegistration.isConfirmed()) {
            participationRequests.open(savedRegistration.getId(), Trigger.REPLACEMENT);
        }
        if (savedRegistration.hasAcceptedPairTerms()) {
            var offer = pairTerms.acceptedOffer(oldPlayerReg.getTournament(), savedRegistration.getTerms());
            notificationService.sendPairTermsNotice(newPlayer, offer, tournamentDto.getClubId(), previousStatus);
        } else {
            notificationService.sendRegistrationStatusEmail(newPlayer, tournamentDto, previousStatus,
                    savedRegistration.getWaitlistPosition());
        }
        log.info("Player replaced successfully in tournament {}", tournamentDto.getId());

        return savedRegistration;
    }

    /**
     * Единственная проверка: не зарегистрирован ли игрок в этом турнире.
     * Сообщение различает заявителя и партнёра, которого он пытается добавить, — иначе игрок,
     * регистрирующий партнёра, читал бы "Ya estás registrado" как сообщение о себе самом.
     */
    private void checkPlayerNotRegisteredInThisTournament(Long tournamentId, Long playerId) {
        checkPlayerNotRegisteredInThisTournament(tournamentId, playerId, false);
    }

    private void checkPlayerNotRegisteredInThisTournament(Long tournamentId, Long playerId, boolean isPartner) {
        Optional<PairRegistration> existingReg =
                pairs.forPlayer(tournamentId, playerId);

        if (existingReg.filter(row -> Boolean.TRUE.equals(row.getIsActive())).isPresent()) {
            throw new PairRegistrationException(isPartner ? PairRegistrationException.Reason.PARTNER_ALREADY_REGISTERED
                    : PairRegistrationException.Reason.ALREADY_REGISTERED, isPartner
                    ? "Tu compañero ya está registrado en este torneo" : "Ya estás registrado en este torneo");
        }
    }

    private void sendPartnerReserveEmail(PairRegistration reg, TournamentCard tournament) {
        String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        String timeStr = tournament.fields().horaInicio() != null
                ? tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"))
                : "";
        String clubName = resolveClubName(tournament.fields().clubId());
        String tournamentUrl = baseUrl + "/torneo/" + tournament.id();

        Profile player = reg.getPlayer();
        if (player.isGuestAccount()) return;
        AfterCommit.run(() -> emailService.sendPartnerReserveEmail(player.email(), player.nombre(),
                tournament.fields().nombre(), dateStr, timeStr, clubName, tournamentUrl, player.locale()));
    }

    private String resolveClubName(Long clubId) {
        if (clubId == null) {
            return "";
        }
        return clubReads.findById(clubId).map(ClubDetails::name).orElse("");
    }

    // ── Соло-регистрация на парный турнир ────────────────────────────────────

    @Transactional
    public TournamentRegistrationDto registerSoloForDoubleTournament(
            Long tournamentId, Long playerId, SoloDoubleRegistrationDto dto) {

        TournamentCard tournament = tournaments.lock(tournamentId)
                .orElseThrow(() -> new TournamentRegistrationException("Torneo no encontrado"));

        if (tournament.fields().modalidad() != Modalidad.DOBLES) {
            throw new TournamentRegistrationException("Este no es un torneo de dobles");
        }
        if (tournament.fields().estado() != TournamentStatus.REGISTRO_ABIERTO) {
            throw new TournamentRegistrationException("El registro para este torneo no está abierto");
        }

        Profile player = players.findById(playerId)
                .orElseThrow(() -> new TournamentRegistrationException("Jugador no encontrado"));

        // Правило "±1 ступень" для самостоятельной регистрации
        TournamentLevelPolicy.assertEligible(tournament.fields().tipo(), tournament.fields().categoriaNivel(),
                player.nivelJugador(), messageSource, LocaleContextHolder.getLocale());

        checkPlayerNotRegisteredInThisTournament(tournamentId, playerId);

        RegistrationStatus status = "SEARCH".equals(dto.getSoloType())
                ? RegistrationStatus.SOLO_SEARCH
                : RegistrationStatus.SOLO_ADD_LATER;

        PairRegistration candidate = PairRegistration.builder()
                .tournament(tournament)
                .player(player)
                .status(status)
                .queuedAt(LocalDateTime.now())
                .isActive(true)
                .isDoubleRegistration(false)
                .shareContacts(Boolean.TRUE.equals(dto.getShareContacts()))
                .partnerActionToken(PartnerActionTokens.generate())
                .build();

        PairRegistration reg = pairs.saveOrReactivate(candidate);
        sendPartnerReserveEmail(reg, tournament);

        String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        String adminUrl = baseUrl + "/admin/tournaments/" + tournamentId;
        String soloType = dto.getSoloType();
        AfterCommit.run(() -> emailService.sendAdminSoloRegistrationNotification(adminEmail,
                player.getNombreCompleto(), player.email(), player.telefono(), player.telegramUsername(),
                tournament.fields().nombre(), dateStr, null, soloType, adminUrl));

        if (status == RegistrationStatus.SOLO_SEARCH) {
            String tournamentUrl = baseUrl + "/torneo/" + tournamentId;
            pairs.lookingForPartner(tournamentId).stream()
                    .map(TournamentRegistrations.View::player)
                    .filter(searcher -> !searcher.id().equals(playerId))
                    .forEach(searcher -> AfterCommit.run(() -> emailService.sendLookingForPartnerNotification(
                            searcher.email(), searcher.getNombreCompleto(), tournament.fields().nombre(),
                            dateStr, tournamentUrl, searcher.locale())));
        }

        log.info("Solo double registration created: tournamentId={}, playerId={}, type={}",
                tournamentId, playerId, dto.getSoloType());

        return registrationMapper.toDto(reg.view());
    }

    private void notifyPair(PairRegistration main, PairRegistration partner) {
        notificationService.sendPairRegistrationEmails(main.view(), partner.view(), main.getTournament());
    }

    private static void recordAcceptance(PairRegistration row, PairTermsService.Offer offer, Long booker,
                                         LocalDateTime acceptedAt) {
        row.setTerms(new PairRegistration.Terms(offer.version(), acceptedAt, booker, offer.pricePerPlayer(),
                offer.currency(), offer.freeUntil().toLocalDateTime(), PairCancellationPolicy.LATE_FRACTION));
    }

    private void notifyPairWithTerms(PairRegistration row, Profile main, Profile partner) {
        var offer = pairTerms.acceptedOffer(row.getTournament(), row.getTerms());
        notificationService.sendPairTermsNotice(partner, offer, row.getTournament().fields().clubId(), row.getStatus());
        notificationService.sendPairTermsNotice(main, offer, row.getTournament().fields().clubId(), row.getStatus());
    }

    private PairRegistration partnerWithTerms(PairRegistration source, PairRegistration partner) {
        if (source.hasAcceptedPairTerms()) {
            partner.setTerms(source.getTerms());
        }
        return partner;
    }

    // ── Добавление данных пары к SOLO_ADD_LATER регистрации ──────────────────

    @Transactional
    public TournamentRegistrationDto addPartnerToSoloRegistration(
            Long tournamentId, Long playerId, PartnerRegistrationDto partnerDto) {

        tournaments.lock(tournamentId)
                .orElseThrow(() -> new PairRegistrationException(PairRegistrationException.Reason.TOURNAMENT_NOT_FOUND, "Torneo no encontrado"));
        PairRegistration soloReg = pairs
                .forPlayer(tournamentId, playerId)
                .orElseThrow(() -> new PairRegistrationException(PairRegistrationException.Reason.NO_PENDING_PARTNER, "No tienes una inscripción en este torneo"));

        // Заявка без партнёра принимается при поиске пары, до дедлайна добавления
        // партнёра и после перевода в резерв (WAITLIST без сформированной пары).
        boolean isReserveWithoutPartner = soloReg.getStatus() == RegistrationStatus.WAITLIST
                && soloReg.getPartner() == null
                && !Boolean.TRUE.equals(soloReg.getIsDoubleRegistration());
        boolean isPendingSolo = soloReg.getStatus() == RegistrationStatus.SOLO_ADD_LATER
                || soloReg.getStatus() == RegistrationStatus.SOLO_SEARCH;
        boolean isReplacementNeeded = soloReg.getStatus() == RegistrationStatus.CONFIRMED
                && Boolean.TRUE.equals(soloReg.getIsDoubleRegistration())
                && soloReg.getPartner() == null
                && soloReg.getMainPlayerId() != null;
        boolean retainedPair = soloReg.getMainPlayerId() != null;

        if (!Boolean.TRUE.equals(soloReg.getIsActive())
                || !(isPendingSolo || isReserveWithoutPartner || isReplacementNeeded)) {
            throw new PairRegistrationException(PairRegistrationException.Reason.NO_PENDING_PARTNER, "No tienes una inscripción pendiente de compañero en este torneo");
        }

        Profile mainPlayer = soloReg.getPlayer();
        TournamentCard tournament = soloReg.getTournament();
        PairTermsService.Offer offer = !retainedPair && pairTerms.canFormFromSolo(soloReg.view())
                ? pairTerms.validateNewBooking(tournamentId, partnerDto.getPairTermsToken()) : null;
        if (offer == null && partnerDto.getPairTermsToken() != null) {
            PairTermsService.requireToken("", partnerDto.getPairTermsToken());
        }

        checkManualPartnerIsNotSelf(partnerDto, mainPlayer);
        Profile partner = findRegistrationPartner(partnerDto).map(existing -> {
            if (existing.id().equals(playerId)) {
                throw new PairRegistrationException(PairRegistrationException.Reason.SELF_PARTNER);
            }
            checkPartnerLevel(tournament.fields().tipo(), tournament.fields().categoriaNivel(), existing);
            return existing;
        }).orElseGet(() -> players.createUnconfirmed(createPlayerFromPartnerData(partnerDto)));

        var existingSolo = pairs.forPlayer(tournamentId, partner.id())
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()));
        if (existingSolo.isPresent() && !existingSolo.orElseThrow().isPairableSolo()) {
            throw new PairRegistrationException(PairRegistrationException.Reason.PARTNER_ALREADY_REGISTERED, "Tu compañero ya está registrado en este torneo");
        }

        var partnerReg = existingSolo.orElseGet(() -> PairRegistration.builder()
                .tournament(tournament).player(partner).isActive(true).build());
        UUID bookingId = soloReg.getPairBookingId() == null ? UUID.randomUUID() : soloReg.getPairBookingId();
        Long bookedBy = soloReg.getPairBookedBy() == null ? playerId : soloReg.getPairBookedBy();
        LocalDateTime queuedAt = earliestQueueTime(soloReg, partnerReg);

        attachAdminPartner(soloReg, partner, playerId, bookingId);
        attachAdminPartner(partnerReg, mainPlayer, playerId, bookingId);
        soloReg.setPairBookedBy(bookedBy);
        partnerReg.setPairBookedBy(bookedBy);
        soloReg.setQueuedAt(queuedAt);
        partnerReg.setQueuedAt(queuedAt);
        if (offer != null) recordAcceptance(soloReg, offer, playerId, PairTermsService.now());

        if (isReplacementNeeded) {
            partnerReg.confirm();
            partnerReg.setPosition(soloReg.getPosition());
        } else {
            int position = registrations.nextWaitlistPosition(tournamentId);
            soloReg.moveToWaitlist(position);
            partnerReg.moveToWaitlist(position);
        }

        PairRegistration savedMain = pairs.save(soloReg);
        PairRegistration savedPartner = pairs.saveOrReactivate(partnerWithTerms(soloReg, partnerReg));
        if (isReplacementNeeded) {
            participationRequests.open(savedPartner.getId(), Trigger.REPLACEMENT, playerId);
        } else {
            tournamentService.processWaitlistForTournament(tournamentId);
            savedMain = pairs.find(savedMain.getId()).orElseThrow();
            savedPartner = pairs.find(savedPartner.getId()).orElseThrow();
        }

        if (savedMain.hasAcceptedPairTerms()) {
            notifyPairWithTerms(savedMain, mainPlayer, partner);
        } else if (isReplacementNeeded || savedMain.isInWaitlist()) {
            notifyPair(savedMain, savedPartner);
        }

        log.info("Solo→pair converted: tournamentId={}, mainPlayerId={}, partnerId={}",
                tournamentId, playerId, partner.id());

        return registrationMapper.toDto(savedMain.view());
    }

    @Transactional(readOnly = true)
    public List<LookingForPartnerDto> getLookingForPartnerPlayers(Long tournamentId) {
        return pairs.lookingForPartner(tournamentId)
                .stream()
                .map(registrationMapper::toLookingDto).toList();
    }

    // ── Предложить пару (Variant A) ────────────────────────────────────────────

    private record PairProposalEmail(Profile recipient, String proposerName, String tournamentName,
                                     String date, String token, long proposerRegistrationId) {}

    private PairProposalEmail preparePairProposal(Long tournamentId, Long proposerPlayerId, Long targetRegistrationId) {
        tournaments.lock(tournamentId)
                .orElseThrow(() -> new TournamentRegistrationException("Torneo no encontrado"));
        PairRegistration target = pairs.find(targetRegistrationId)
                .orElseThrow(() -> new TournamentRegistrationException("Inscripción no encontrada"));

        if (!target.getTournament().id().equals(tournamentId)) {
            throw new TournamentRegistrationException("La inscripción no pertenece a este torneo");
        }
        if (!target.canFormPairThroughSearch()) {
            throw new TournamentRegistrationException("Este jugador ya tiene pareja");
        }
        if (target.getPlayer().id().equals(proposerPlayerId)) {
            throw new TournamentRegistrationException("No puedes proponerte pareja a ti mismo");
        }

        PairRegistration proposerReg = pairs
                .forPlayer(tournamentId, proposerPlayerId)
                .orElseThrow(() -> new TournamentRegistrationException(
                        "Debes estar inscripto en el torneo para proponer pareja"));

        if (!proposerReg.canFormPairThroughSearch()
                || (proposerReg.needsReplacementInMain() && target.needsReplacementInMain())) {
            throw new TournamentRegistrationException(
                    "Solo puedes proponer pareja si estás inscripto sin compañero");
        }

        proposalResponses.record(target.getPartnerRegistrationToken(), Response.EXPIRED);
        String token = "PP_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase();
        target.setPartnerRegistrationToken(token);
        target.setPartnerTokenExpiry(LocalDateTime.now().plusHours(TOKEN_EXPIRY_HOURS));
        target.setPairProposerRegId(proposerReg.getId());
        pairs.save(target);

        var event = target.getTournament().fields();
        String date = event.fechaInicio().atTime(event.horaInicio()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
        return new PairProposalEmail(target.getPlayer(), proposerReg.getPlayer().getNombreCompleto(),
                event.nombre(), date, token, proposerReg.getId());
    }

    @Transactional
    public void proposePair(Long tournamentId, Long proposerPlayerId, Long targetRegistrationId) {
        var proposal = preparePairProposal(tournamentId, proposerPlayerId, targetRegistrationId);
        String acceptUrl = baseUrl + "/double-registration/accept-pair?token=" + proposal.token();
        AfterCommit.run(() -> emailService.sendPairProposalEmail(proposal.recipient().email(),
                proposal.recipient().getNombreCompleto(), proposal.proposerName(), proposal.tournamentName(),
                proposal.date(), acceptUrl, proposal.recipient().locale()));

        log.info("Предложение пары сохранено: tournamentId={}, proposerRegId={}, targetRegId={}",
                tournamentId, proposal.proposerRegistrationId(), targetRegistrationId);
    }

    @Transactional
    public TournamentRegistrationDto acceptPairProposal(String token) {
        lockTournamentForPairToken(token);
        PairRegistration target = pairs
                .byInvitation(token)
                .orElseThrow(() -> new TournamentRegistrationException("Token inválido o expirado"));

        if (target.getPartnerTokenExpiry() == null
                || target.getPartnerTokenExpiry().isBefore(LocalDateTime.now())) {
            throw new TournamentRegistrationException("La propuesta expiró. El jugador puede enviarte una nueva.");
        }
        if (target.getPairProposerRegId() == null) {
            throw new TournamentRegistrationException("Token inválido");
        }
        if (!target.canFormPairThroughSearch()) {
            throw new TournamentRegistrationException("Ya tenés pareja confirmada en este torneo");
        }

        PairRegistration proposer = pairs
                .find(target.getPairProposerRegId())
                .orElseThrow(() -> new TournamentRegistrationException("Inscripción del compañero no encontrada"));

        if (!proposer.canFormPairThroughSearch() || !proposer.getTournament().id().equals(target.getTournament().id())
                || (proposer.needsReplacementInMain() && target.needsReplacementInMain())) {
            throw new TournamentRegistrationException(
                    "El compañero ya no está disponible (tiene pareja o canceló su inscripción)");
        }

        proposalResponses.record(token, Response.ACCEPTED);
        if (proposer.needsReplacementInMain()) {
            formReplacementFromSearch(proposer, target);
        } else if (target.needsReplacementInMain()) {
            formReplacementFromSearch(target, proposer);
        } else {
            formPairFromSolo(proposer, target, proposer.getPlayer().id());
        }

        log.info("Pair accepted: targetRegId={}, proposerRegId={}, tournamentId={}",
                target.getId(), proposer.getId(), target.getTournament().id());

        return registrationMapper.toDto(pairs.find(target.getId()).orElseThrow().view());
    }

    @Transactional
    public Response declinePairProposal(String token) {
        if (token == null || !token.startsWith("PP_") || token.length() > 64) return Response.EXPIRED;
        var tournament = pairs.tournamentForInvitation(token);
        tournament.ifPresent(tournaments::lock);

        var saved = proposalResponses.find(token);
        if (saved.isPresent()) return saved.orElseThrow();

        return pairs.byInvitation(token)
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()) && row.getPairProposerRegId() != null
                        && row.getPartnerTokenExpiry() != null && row.getPartnerTokenExpiry().isAfter(LocalDateTime.now()))
                .flatMap(target -> pairs.find(target.getPairProposerRegId())
                        .filter(proposer -> Boolean.TRUE.equals(proposer.getIsActive()))
                        .map(proposer -> declinePairProposal(token, proposer, target)))
                .orElse(Response.EXPIRED);
    }

    private Response declinePairProposal(String token, PairRegistration proposer, PairRegistration target) {
        if (!target.canFormPairThroughSearch() || !proposer.canFormPairThroughSearch()) {
            return Response.PAIR_FORMED;
        }
        proposalResponses.record(token, Response.DECLINED);
        target.setPartnerRegistrationToken(null);
        target.setPartnerTokenExpiry(null);
        target.setPairProposerRegId(null);
        pairs.save(target);
        return Response.DECLINED;
    }

    private void formReplacementFromSearch(PairRegistration remaining, PairRegistration newcomer) {
        var tournament = remaining.getTournament();
        if (!pairTerms.isCancellable(tournament)) {
            throw new TournamentRegistrationException("No se puede reemplazar al jugador después del inicio");
        }
        TournamentLevelPolicy.assertEligible(tournament.fields().tipo(), tournament.fields().categoriaNivel(),
                newcomer.getPlayer().nivelJugador(), messageSource, LocaleContextHolder.getLocale());
        Long mainPlayerId = remaining.getPlayer().id();
        UUID bookingId = remaining.getPairBookingId() == null ? UUID.randomUUID() : remaining.getPairBookingId();
        attachAdminPartner(remaining, newcomer.getPlayer(), mainPlayerId, bookingId);
        attachAdminPartner(newcomer, remaining.getPlayer(), mainPlayerId, bookingId);
        newcomer.setPairBookedBy(remaining.getPairBookedBy());
        newcomer.setQueuedAt(remaining.queueTime());
        newcomer.confirm();
        newcomer.setPosition(remaining.getPosition());
        partnerWithTerms(remaining, newcomer);
        pairs.savePair(remaining, newcomer);
        participationRequests.open(newcomer.getId(), Trigger.REPLACEMENT, mainPlayerId);
    }

    private void lockTournamentForPairToken(String token) {
        pairs.tournamentForInvitation(token)
                .flatMap(tournaments::lock)
                .orElseThrow(() -> new TournamentRegistrationException("Token inválido o expirado"));
    }

    // ── Self-service действия из email для резервной заявки без партнёра ──────────────────────

    private PairRegistration findEligibleReserveByToken(String token) {
        PairRegistration reg = pairs.byReserveLink(token)
                .orElseThrow(() -> new TournamentRegistrationException("Enlace inválido o expirado"));

        if (!reg.isPairableSolo()) {
            throw new TournamentRegistrationException(
                    "Esta inscripción ya no está pendiente de compañero (fue cancelada, completada o confirmada)");
        }
        return reg;
    }

    /** No-op: solo registra que el jugador respondió que su inscripción sigue vigente. */
    @Transactional(readOnly = true)
    public void confirmReserveStillActive(String token) {
        PairRegistration reg = findEligibleReserveByToken(token);
        log.info("Reserve registration confirmed as still active: registrationId={}", reg.getId());
    }

    @Transactional(readOnly = true)
    public ReserveCancelPreviewDto previewReserveCancellation(String token) {
        PairRegistration reg = findEligibleReserveByToken(token);
        TournamentCard tournament = reg.getTournament();
        String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                + (tournament.fields().horaInicio() != null
                        ? " " + tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"))
                        : "");

        return new ReserveCancelPreviewDto(
                reg.getPlayer().getNombreCompleto(),
                tournament.fields().nombre(),
                dateStr,
                resolveClubName(tournament.fields().clubId())
        );
    }

    @Transactional
    public void cancelReserveByToken(String token) {
        Long tournamentId = pairs.tournamentForReserveLink(token)
                .orElseThrow(() -> new TournamentRegistrationException("Enlace inválido o expirado"));
        tournaments.lock(tournamentId)
                .orElseThrow(() -> new TournamentRegistrationException("Tournament not found"));
        PairRegistration reg = pairs.byReserveLink(token)
                .orElseThrow(() -> new TournamentRegistrationException("Enlace inválido o expirado"));

        // Idempotente: si ya fue cancelada (p. ej. doble clic en el email), no es un error.
        if (reg.isCancelled()) {
            log.info("Reserve registration already cancelled: registrationId={}", reg.getId());
            return;
        }
        if (!reg.isPairableSolo()) {
            throw new TournamentRegistrationException(
                    "Esta inscripción ya no está pendiente de compañero (fue completada o confirmada)");
        }

        TournamentCard tournament = reg.getTournament();
        cancellations.cancel(List.of(Candidate.from(reg.view())), CancellationContext.reserveLink(), "No puede participar (desde email)");
        sendRegistrationCancelledEmail(reg, tournament);
        log.info("Reserve registration cancelled by player via email link: registrationId={}", reg.getId());
    }

    private void sendRegistrationCancelledEmail(PairRegistration reg, TournamentCard tournament) {
        if (reg.getPlayer().isGuestAccount()) {
            GuestPartnerNotice.forward(emailService, reg.getPlayer(), reg.getPartner(), reg.getPairBookedBy(),
                    reg.getMainPlayerId(), tournament.fields().nombre(), GuestPartnerNotice.Kind.CANCELLED);
            return;
        }
        String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        String timeStr = tournament.fields().horaInicio() != null
                ? tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"))
                : "";
        String clubName = resolveClubName(tournament.fields().clubId());

        String email = reg.getPlayer().email();
        String name = reg.getPlayer().nombre();
        var locale = reg.getPlayer().locale();
        String tournamentName = tournament.fields().nombre();
        AfterCommit.run(() -> emailService.sendRegistrationCancelledEmail(
                email, name, tournamentName, dateStr, timeStr, clubName, null, locale));
    }

    // ── Объединить двух соло-игроков в пару (Variant C — admin) ──────────────

    @Transactional
    public RegistrationStatus adminPairSoloPlayers(Long tournamentId, Long regId1, Long regId2) {
        TournamentCard tournament = tournaments.lock(tournamentId)
                .orElseThrow(() -> adminPairError("admin.tournaments.details.pair.invalid"));
        if (tournament.fields().modalidad() != Modalidad.DOBLES) {
            throw adminPairError("admin.tournaments.details.pair.invalid");
        }
        if (regId1.equals(regId2)) {
            throw adminPairError("admin.tournaments.details.pair.distinct");
        }

        PairRegistration reg1 = requirePairableSolo(tournamentId, regId1);
        PairRegistration reg2 = requirePairableSolo(tournamentId, regId2);
        var status = formPairFromSolo(reg1, reg2, null);
        log.info("Сформирована пара администратором: tournamentId={}, regId1={}, regId2={}, status={}",
                tournamentId, regId1, regId2, status);
        return status;
    }

    private RegistrationStatus formPairFromSolo(PairRegistration main, PairRegistration partner, Long bookedBy) {
        Long tournamentId = main.getTournament().id();
        Long mainPlayerId = main.getPlayer().id();
        UUID pairBookingId = UUID.randomUUID();
        LocalDateTime queuedAt = earliestQueueTime(main, partner);
        int position = registrations.nextWaitlistPosition(tournamentId);

        attachAdminPartner(main, partner.getPlayer(), mainPlayerId, pairBookingId);
        attachAdminPartner(partner, main.getPlayer(), mainPlayerId, pairBookingId);
        var pair = List.of(main, partner);
        pair.forEach(row -> {
            row.setQueuedAt(queuedAt);
            row.setPairBookedBy(bookedBy);
            row.moveToWaitlist(position);
        });

        pairs.savePair(main, partner);
        tournamentService.processWaitlistForTournament(tournamentId);
        var savedMain = pairs.find(main.getId()).orElseThrow();
        if (savedMain.isInWaitlist()) {
            notifyPair(savedMain, pairs.find(partner.getId()).orElseThrow());
        }
        return savedMain.getStatus();
    }

    private LocalDateTime earliestQueueTime(PairRegistration first, PairRegistration second) {
        return Stream.of(first.queueTime(), second.queueTime()).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElseGet(LocalDateTime::now);
    }

    private PairRegistration requirePairableSolo(Long tournamentId, Long registrationId) {
        return pairs.find(registrationId)
                .filter(reg -> tournamentId.equals(reg.getTournament().id()))
                .filter(PairRegistration::isPairableSolo)
                .orElseThrow(() -> adminPairError("admin.tournaments.details.pair.invalid"));
    }

    private TournamentRegistrationException adminPairError(String key) {
        return new TournamentRegistrationException(messageSource.getMessage(key, null, LocaleContextHolder.getLocale()));
    }

    private void attachAdminPartner(PairRegistration registration, Profile partner,
                                    Long mainPlayerId, UUID pairBookingId) {
        registration.setPartner(partner);
        registration.setIsDoubleRegistration(true);
        registration.setMainPlayerId(mainPlayerId);
        registration.setPairBookingId(pairBookingId);
        registration.setPartnerFirstName(partner.nombre());
        registration.setPartnerLastName(partner.apellido());
        registration.setPartnerPhone(partner.telefono());
        registration.setPartnerEmail(partner.email());
        registration.setPartnerTelegram(partner.telegramUsername());
        proposalResponses.record(registration.getPartnerRegistrationToken(), Response.PAIR_FORMED);
        registration.setReplacementSearch(false);
        registration.setPartnerRegistrationToken(null);
        registration.setPartnerTokenExpiry(null);
        registration.setPairProposerRegId(null);
        registration.setPartnerActionToken(null);
    }
}
