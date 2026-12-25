package com.padle.core.application.registration;



import com.padle.core.application.identity.PlayerContacts;
import com.padle.core.application.identity.PlayerIdentity;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.PairProposalResponses.Response;
import lombok.RequiredArgsConstructor;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.Locale;
import java.util.stream.Stream;

@RequiredArgsConstructor
public class PairTournamentRegistration {
    public interface Event {
        Long getId();
        Long getClubId();
        String getNombre();
        String getCategoriaNivel();
        String getCancellationDeadlineFormatted();
        Modalidad getModalidad();
        TournamentType getTipo();
        TournamentStatus getEstado();
        java.time.LocalDate getFechaInicio();
        java.time.LocalTime getHoraInicio();
        void setEstado(TournamentStatus status);
        void setCupoMax(Integer capacity);
    }

    public interface Partner {
        Long getExistingUserId();
        String getPairTermsToken();
        String getNombre();
        String getApellido();
        String getEmail();
        String getTelefono();
        String getTelegramUsername();
    }

    public interface Solo {
        String getSoloType();
        Boolean getShareContacts();
    }

    public interface Cancellation {
        void replacement(TournamentRegistrations.View row, Long actorId, String reason);
        void reserve(TournamentRegistrations.View row, String reason);
    }

    public interface Participation {
        void open(long registrationId, Trigger trigger);
        void open(long registrationId, Trigger trigger, long bookedBy);
    }

    public interface Mail {
        void reserve(PairRegistration row, TournamentCard event);
        void solo(Profile player, TournamentCard tournament, String soloType);
        void looking(Profile other, TournamentCard tournament);
        void proposal(Proposal proposal);
        void cancelled(PairRegistration row, TournamentCard event);
    }

    public record Reserve(String playerName, String tournamentName, String tournamentDate, String clubName) {}

    public interface Notices {
        void sendGuestRegistrationStatus(TournamentRegistrations.View row, String name, RegistrationStatus status);
        void sendPairTermsNotice(Profile player, PairBookingTerms.Offer offer, Long clubId, RegistrationStatus status);
        void sendRegistrationStatusEmail(Profile player, Event event, RegistrationStatus status, Integer position);
        void sendPairRegistrationEmails(TournamentRegistrations.View main, TournamentRegistrations.View partner, TournamentCard card);
        void sendPartnerReplacedNotice(Profile player, PairReplacementNotices.Notice notice);
    }


    private final Cancellation cancellations;
    private final PlayerProfiles players;
    private final PlayerContacts contacts;
    private final PairRegistrations pairs;
    private final TournamentRegistrations registrations;
    private final PairRegistrationCommand registrationCommand;
    private final PairMembershipCommand membership;
    private final Notices notificationService;
    private final Mail mail;
    private final TournamentCardStore tournaments;
    private final PairBookingTerms pairTerms;
    private final Participation participationRequests;
    private final PairProposalResponses proposalResponses;
    private final PairReplacementNotices replacementNotices;
    private final RegistrationMessages messages;
    private final java.util.function.Consumer<Long> processWaitlist;
    private final InternalClubReadPort clubReads;
    private final java.util.function.Function<String, String> encodePassword;



    private static final System.Logger LOG = System.getLogger(PairTournamentRegistration.class.getName());
    private static final int TOKEN_EXPIRY_HOURS = 48;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    public TournamentRegistrations.View registerForDoubleTournament(
            Event tournamentDto,
            Long mainPlayerId,
            Partner partnerDto) {

        Long tournamentId = tournamentDto.getId();
        LOG.log(System.Logger.Level.INFO, "Регистрация пары: tournamentId={0}, mainPlayerId={1}", tournamentId, mainPlayerId);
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

        var offer = pairTerms.validateNewBooking(tournamentDto.getId(), partnerDto.getPairTermsToken());
        Profile mainPlayer = players.findById(mainPlayerId)
                .orElseThrow(() -> new PairRegistrationException(PairRegistrationException.Reason.PLAYER_NOT_FOUND, "Jugador principal no encontrado"));

        // Правило "±1 ступень" для самостоятельной регистрации
        TournamentType tipo = tournamentDto.getTipo();
        Nivel categoriaNivel = Nivel.parseOrNull(tournamentDto.getCategoriaNivel());
        try {
            messages.requireLevel(tipo, categoriaNivel, mainPlayer.nivelJugador());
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
        processWaitlist.accept(tournamentId);

        var registration = existingPartner.map(partner ->
                        registerWithExistingPartner(locked, tournamentDto, mainPlayer, partner, offer))
                .orElseGet(() -> registerWithNewPartner(locked, tournamentDto, mainPlayer, partnerDto, offer));

        return registration.view();
    }

    private Optional<Profile> findRegistrationPartner(Partner partnerDto) {
        Optional<Profile> partner = findPartner(partnerDto);
        if (partnerDto.getExistingUserId() == null) {
            return partner;
        }
        return Optional.of(partner.filter(Profile::activo)
                .orElseThrow(() -> new PairRegistrationException(PairRegistrationException.Reason.PARTNER_NOT_FOUND)));
    }

    private void checkManualPartnerIsNotSelf(Partner partner, Profile player) {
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
                    messages.message("tournament.register.category_required"));
            case LEVEL_REQUIRED -> throw new PairRegistrationException(PairRegistrationException.Reason.PARTNER_LEVEL_REQUIRED);
            case LEVEL_MISMATCH -> throw new PairRegistrationException(PairRegistrationException.Reason.PARTNER_LEVEL_MISMATCH);
            case ALLOWED -> { }
        }
    }

    private Optional<Profile> findPartner(Partner partnerDto) {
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
    private Optional<Profile> findPartnerByContact(Partner partnerDto) {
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

    private PairRegistration registerWithExistingPartner(
            TournamentCard event, Event tournamentDto,
            Profile mainPlayer,
            Profile partner,
            Optional<PairBookingTerms.Offer> offer) {

        LOG.log(System.Logger.Level.INFO, "Registering with existing partner: partnerId={0}", partner.id());
        var terms = offer.map(accepted ->
                PairBookingTerms.acceptedSnapshot(accepted, mainPlayer.id(), PairBookingTerms.now()));
        var enrollment = registrationCommand.enroll(event, mainPlayer, partner, terms);
        var placement = enrollment.placement();
        var status = placement.status();
        var position = status == RegistrationStatus.CONFIRMED ? placement.position() : placement.waitlistPosition();
        if (partner.isGuestAccount()) {
            notificationService.sendGuestRegistrationStatus(enrollment.partner().view(), tournamentDto.getNombre(), status);
        }
        offer.ifPresentOrElse(accepted -> {
            notificationService.sendPairTermsNotice(partner, accepted, tournamentDto.getClubId(), status);
            notificationService.sendPairTermsNotice(mainPlayer, accepted, tournamentDto.getClubId(), status);
        }, () -> {
            notificationService.sendRegistrationStatusEmail(partner, tournamentDto, status, position);
            notificationService.sendRegistrationStatusEmail(mainPlayer, tournamentDto, status, position);
        });
        return enrollment.main();
    }

    private PairRegistration registerWithNewPartner(
            TournamentCard event, Event tournamentDto,
            Profile mainPlayer,
            Partner partnerDto,
            Optional<PairBookingTerms.Offer> offer) {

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
    private PlayerProfiles.NewPlayer createPlayerFromPartnerData(Partner partnerDto) {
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
                encodePassword.apply(generateGuestPassword()), null, false, null, null);
    }

    private String generateGuestPassword() {
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    public TournamentRegistrations.View confirmPartnerRegistration(String token) {
        lockTournamentForPairToken(token);
        LOG.log(System.Logger.Level.INFO, "Подтверждение регистрации партнёра");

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

        processWaitlist.accept(tournament.id());

        PairRegistration refreshedRegistration = pairs.find(savedRegistration.getId())
                .orElse(savedRegistration);
        PairRegistration refreshedPartnerRegistration = pairs
                .find(savedPartnerRegistration.getId()).orElse(savedPartnerRegistration);

        if (refreshedRegistration.getStatus() == RegistrationStatus.WAITLIST) {
            notifyPair(refreshedRegistration, refreshedPartnerRegistration);
        }

        return refreshedRegistration.view();
    }

    public TournamentRegistrations.View replacePlayerInPair(
            Event tournamentDto,
            Long oldPlayerId,
            Partner newPlayerDto,
            String reason) {

        LOG.log(System.Logger.Level.INFO, "Replacing player {0} in tournament {1} with new player", oldPlayerId, tournamentDto.getId());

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
        return applyPairReplacement(tournamentDto, oldPlayerReg, partnerReg, newPlayerDto, reason, oldPlayerId).view();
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

    public boolean canReplaceCurrentPartner(Long tournamentId, Long bookerId) {
        return pairs.forPlayer(tournamentId, bookerId)
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()))
                .filter(row -> canReplaceCurrentPartner(row, bookerId)).isPresent();
    }

    public void replaceCurrentPartner(Event tournamentDto, Long bookerId, Long expectedPartnerId,
                                      Partner candidate) {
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

    private PairRegistration applyPairReplacement(Event tournamentDto, PairRegistration oldPlayerReg,
                                                        PairRegistration partnerReg, Partner newPlayerDto,
                                                        String reason, Long actorId) {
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
            LOG.log(System.Logger.Level.INFO, "New player already exists: {0}", newPlayer.id());
            checkPlayerNotRegisteredInThisTournament(tournamentDto.getId(), newPlayer.id(), true);
        } else {
            LOG.log(System.Logger.Level.INFO, "Creating new partner account directly (instant, no invitation wait): {0} {1}",
                    newPlayerDto.getNombre(), newPlayerDto.getApellido());
            // Проверка дубля (нормализованная, под локом) уже выполнена выше, в
            // findPartnerByContact — см. комментарий в registerWithNewPartner.
            newPlayer = players.createUnconfirmed(createPlayerFromPartnerData(newPlayerDto));
        }

        // Сохраняем историю отмены и платежей прежнего участника.
        cancellations.replacement(oldPlayerReg.view(), actorId, reason);

        var savedRegistration = membership.replaceMember(oldPlayerReg, partnerReg, newPlayer);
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
        LOG.log(System.Logger.Level.INFO, "Player replaced successfully in tournament {0}", tournamentDto.getId());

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



    private String resolveClubName(Long clubId) {
        if (clubId == null) {
            return "";
        }
        return clubReads.findById(clubId).map(ClubDetails::name).orElse("");
    }

    // ── Соло-регистрация на парный турнир ────────────────────────────────────

    public TournamentRegistrations.View registerSoloForDoubleTournament(
            Long tournamentId, Long playerId, Solo dto) {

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
        messages.requireLevel(tournament.fields().tipo(), tournament.fields().categoriaNivel(),
                player.nivelJugador());

        checkPlayerNotRegisteredInThisTournament(tournamentId, playerId);

        RegistrationStatus status = "SEARCH".equals(dto.getSoloType())
                ? RegistrationStatus.SOLO_SEARCH
                : RegistrationStatus.SOLO_ADD_LATER;

        var reg = registrationCommand.enrollSolo(tournament, player, status, Boolean.TRUE.equals(dto.getShareContacts()));
        mail.reserve(reg, tournament);

        mail.solo(player, tournament, dto.getSoloType());
        if (status == RegistrationStatus.SOLO_SEARCH) {
            pairs.lookingForPartner(tournamentId).stream()
                    .map(TournamentRegistrations.View::player)
                    .filter(searcher -> !searcher.id().equals(playerId))
                    .forEach(searcher -> mail.looking(searcher, tournament));
        }

        LOG.log(System.Logger.Level.INFO, "Solo double registration created: tournamentId={0}, playerId={1}, type={2}",
                tournamentId, playerId, dto.getSoloType());

        return reg.view();
    }

    private void notifyPair(PairRegistration main, PairRegistration partner) {
        notificationService.sendPairRegistrationEmails(main.view(), partner.view(), main.getTournament());
    }

    private void notifyPairWithTerms(PairRegistration row, Profile main, Profile partner) {
        var offer = pairTerms.acceptedOffer(row.getTournament(), row.getTerms());
        notificationService.sendPairTermsNotice(partner, offer, row.getTournament().fields().clubId(), row.getStatus());
        notificationService.sendPairTermsNotice(main, offer, row.getTournament().fields().clubId(), row.getStatus());
    }

    // ── Добавление данных пары к SOLO_ADD_LATER регистрации ──────────────────

    public TournamentRegistrations.View addPartnerToSoloRegistration(
            Long tournamentId, Long playerId, Partner partnerDto) {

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
        Optional<PairBookingTerms.Offer> offer = !retainedPair && pairTerms.canFormFromSolo(soloReg.view())
                ? pairTerms.validateNewBooking(tournamentId, partnerDto.getPairTermsToken()) : Optional.empty();
        if (offer.isEmpty() && partnerDto.getPairTermsToken() != null) {
            pairTerms.requireToken("", partnerDto.getPairTermsToken());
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

        var terms = offer.map(accepted -> PairBookingTerms.acceptedSnapshot(accepted, playerId, PairBookingTerms.now()));
        var members = registrationCommand.addPartner(soloReg, partner, existingSolo, isReplacementNeeded, terms);
        PairRegistration savedMain = members.main();
        PairRegistration savedPartner = members.partner();
        if (isReplacementNeeded) {
            participationRequests.open(savedPartner.getId(), Trigger.REPLACEMENT, playerId);
        } else {
            processWaitlist.accept(tournamentId);
            savedMain = pairs.find(savedMain.getId()).orElseThrow();
            savedPartner = pairs.find(savedPartner.getId()).orElseThrow();
        }

        if (savedMain.hasAcceptedPairTerms()) {
            notifyPairWithTerms(savedMain, mainPlayer, partner);
        } else if (isReplacementNeeded || savedMain.isInWaitlist()) {
            notifyPair(savedMain, savedPartner);
        }

        LOG.log(System.Logger.Level.INFO, "Solo→pair converted: tournamentId={0}, mainPlayerId={1}, partnerId={2}",
                tournamentId, playerId, partner.id());

        return savedMain.view();
    }

    public List<TournamentRegistrations.View> getLookingForPartnerPlayers(Long tournamentId) {
        return pairs.lookingForPartner(tournamentId);
    }

    // ── Предложить пару (Variant A) ────────────────────────────────────────────

    public record Proposal(Profile recipient, String proposerName, String tournamentName,
                                     String date, String token, long proposerRegistrationId) {}

    private Proposal preparePairProposal(Long tournamentId, Long proposerPlayerId, Long targetRegistrationId) {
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
        return new Proposal(target.getPlayer(), proposerReg.getPlayer().getNombreCompleto(),
                event.nombre(), date, token, proposerReg.getId());
    }

    public void proposePair(Long tournamentId, Long proposerPlayerId, Long targetRegistrationId) {
        var proposal = preparePairProposal(tournamentId, proposerPlayerId, targetRegistrationId);
        mail.proposal(proposal);

        LOG.log(System.Logger.Level.INFO, "Предложение пары сохранено: tournamentId={0}, proposerRegId={1}, targetRegId={2}",
                tournamentId, proposal.proposerRegistrationId(), targetRegistrationId);
    }

    public TournamentRegistrations.View acceptPairProposal(String token) {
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

        LOG.log(System.Logger.Level.INFO, "Pair accepted: targetRegId={0}, proposerRegId={1}, tournamentId={2}",
                target.getId(), proposer.getId(), target.getTournament().id());

        return pairs.find(target.getId()).orElseThrow().view();
    }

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
        messages.requireLevel(tournament.fields().tipo(), tournament.fields().categoriaNivel(),
                newcomer.getPlayer().nivelJugador());
        Long mainPlayerId = remaining.getPlayer().id();
        UUID bookingId = remaining.getPairBookingId() == null ? UUID.randomUUID() : remaining.getPairBookingId();
        registrationCommand.linkPair(remaining, newcomer, bookingId);
        newcomer.setPairBookedBy(remaining.getPairBookedBy());
        newcomer.setQueuedAt(remaining.queueTime());
        newcomer.confirm();
        newcomer.setPosition(remaining.getPosition());
        PairRegistrationCommand.copyAcceptedTerms(remaining, newcomer);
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
    public void confirmReserveStillActive(String token) {
        PairRegistration reg = findEligibleReserveByToken(token);
        LOG.log(System.Logger.Level.INFO, "Reserve registration confirmed as still active: registrationId={0}", reg.getId());
    }

    public Reserve previewReserveCancellation(String token) {
        PairRegistration reg = findEligibleReserveByToken(token);
        TournamentCard tournament = reg.getTournament();
        String dateStr = tournament.fields().fechaInicio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                + (tournament.fields().horaInicio() != null
                        ? " " + tournament.fields().horaInicio().format(DateTimeFormatter.ofPattern("HH:mm"))
                        : "");

        return new Reserve(
                reg.getPlayer().getNombreCompleto(),
                tournament.fields().nombre(),
                dateStr,
                resolveClubName(tournament.fields().clubId())
        );
    }

    public void cancelReserveByToken(String token) {
        Long tournamentId = pairs.tournamentForReserveLink(token)
                .orElseThrow(() -> new TournamentRegistrationException("Enlace inválido o expirado"));
        tournaments.lock(tournamentId)
                .orElseThrow(() -> new TournamentRegistrationException("Tournament not found"));
        PairRegistration reg = pairs.byReserveLink(token)
                .orElseThrow(() -> new TournamentRegistrationException("Enlace inválido o expirado"));

        // Idempotente: si ya fue cancelada (p. ej. doble clic en el email), no es un error.
        if (reg.isCancelled()) {
            LOG.log(System.Logger.Level.INFO, "Reserve registration already cancelled: registrationId={0}", reg.getId());
            return;
        }
        if (!reg.isPairableSolo()) {
            throw new TournamentRegistrationException(
                    "Esta inscripción ya no está pendiente de compañero (fue completada o confirmada)");
        }

        TournamentCard tournament = reg.getTournament();
        cancellations.reserve(reg.view(), "No puede participar (desde email)");
        mail.cancelled(reg, tournament);
        LOG.log(System.Logger.Level.INFO, "Reserve registration cancelled by player via email link: registrationId={0}", reg.getId());
    }



    // ── Объединить двух соло-игроков в пару (Variant C — admin) ──────────────



    public RegistrationStatus pairSoloPlayers(TournamentCard tournament, long firstId, long secondId) {
        if (tournament.fields().modalidad() != Modalidad.DOBLES) {
            throw adminPairError("admin.tournaments.details.pair.invalid");
        }
        if (firstId == secondId) {
            throw adminPairError("admin.tournaments.details.pair.distinct");
        }

        var pair = registrationCommand.findPairableSolos(tournament.id(), firstId, secondId)
                .orElseThrow(() -> adminPairError("admin.tournaments.details.pair.invalid"));
        var status = formPairFromSolo(pair.main(), pair.partner(), null);
        LOG.log(System.Logger.Level.INFO, "Сформирована пара администратором: tournamentId={0}, regId1={1}, regId2={2}, status={3}",
                tournament.id(), firstId, secondId, status);
        return status;
    }

    private RegistrationStatus formPairFromSolo(PairRegistration main, PairRegistration partner, Long bookedBy) {
        Long tournamentId = main.getTournament().id();
        registrationCommand.queuePairFromSolo(main, partner, bookedBy);
        processWaitlist.accept(tournamentId);
        var savedMain = pairs.find(main.getId()).orElseThrow();
        if (savedMain.isInWaitlist()) {
            notifyPair(savedMain, pairs.find(partner.getId()).orElseThrow());
        }
        return savedMain.getStatus();
    }

    private TournamentRegistrationException adminPairError(String key) {
        return new TournamentRegistrationException(messages.message(key));
    }
}
