package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.playoff.TeamPlayoffParticipants;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.Participant;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerNamePolicy;
import com.padle.core.application.identity.PlayingSide;

import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.mapper.PlayerMapper;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.identity.PasswordResetTokens;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.RegistrationSnapshotMapper;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentStorageMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class PlayerService implements TeamPlayoffParticipants {

    private final PlayerRepository playerRepository;
    private final PlayerProfiles profiles;
    private final PlayerNamePolicy playerNames;
    private final PlayerDirectoryService directory;
    private final PlayerPhoneGuard phoneGuard;
    private final PlayerMapper playerMapper;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final TournamentRegistrationRepository registrationRepository;
    private final RegistrationSnapshotMapper registrationSnapshots;
    private final TournamentNotificationService tournamentNotifications;
    private final MessageSource messageSource;
    private final PasswordResetTokens passwordResetTokens;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Transactional
    public PlayerResponseDto confirmarEmail(String codigoConfirmacion) {
        log.info("🔍 Buscando jugador con código: {}", codigoConfirmacion);

        var confirmation = profiles.confirmEmail(codigoConfirmacion)
                .orElseThrow(() -> {
                    log.error("❌ Código de confirmación inválido: {}", codigoConfirmacion);
                    return new IllegalArgumentException("Código de confirmación inválido");
                });

        var player = confirmation.profile();
        if (!confirmation.changed()) {
            log.warn("⚠️ El email ya estaba confirmado para: {}", player.email());
            throw new IllegalArgumentException("El email ya está confirmado");
        }

        log.info("✅ Email confirmado para jugador con ID: {}", player.id());

        // После подтверждения email, обновляем статус регистрации для парных турниров
        updateDoubleRegistrationStatusAfterEmailConfirm(player.id());

        // Enviar email de bienvenida (opcional)
        try {
            emailService.sendWelcomeEmail(
                    player.email(),
                    player.nombre(),
                    player.locale()
            );
        } catch (Exception e) {
            log.error("❌ Error al enviar email de bienvenida: {}", e.getMessage());
        }

        return playerMapper.toResponse(player);
    }

    /**
     * Обновляет статус регистрации после подтверждения email для парных турниров
     */
    private void updateDoubleRegistrationStatusAfterEmailConfirm(long playerId) {
        // Находим все регистрации в статусе PENDING_PARTNER для этого игрока
        List<TournamentRegistration> pendingRegistrations = registrationRepository
                .findActiveDoubleRegistrationsByPlayerId(playerId)
                .stream()
                .filter(reg -> reg.getStatus() == RegistrationStatus.PENDING_PARTNER)
                .toList();

        for (TournamentRegistration registration : pendingRegistrations) {
            // Определяем новый статус на основе наличия места
            RegistrationStatus newStatus = registration.getPosition() != null ?
                    RegistrationStatus.CONFIRMED : RegistrationStatus.WAITLIST;

            registration.setStatus(newStatus);
            registrationRepository.save(registration);

            // Обновляем статус основной регистрации
            registrationRepository.findByTournamentIdAndPlayerId(
                            registration.getTournament().getId(), registration.getMainPlayerId())
                    .ifPresent(mainReg -> {
                        mainReg.setStatus(newStatus);
                        registrationRepository.save(mainReg);

                        tournamentNotifications.sendPairRegistrationEmails(
                                registrationSnapshots.toView(mainReg), registrationSnapshots.toView(registration),
                                TournamentStorageMapper.INSTANCE.snapshot(mainReg.getTournament()));
                    });

            log.info("Updated double registration status to {} for player {}",
                    newStatus, playerId);
        }
    }

    public PlayerResponseDto obtenerJugadorPorEmail(String email) {
        return directory.obtenerJugadorPorEmail(email);
    }

    public List<PlayerResponseDto> getAllPlayers() {
        return directory.getAllPlayers();
    }

    public List<PlayerResponseDto> searchActivePlayers(String query) {
        return directory.searchActivePlayers(query);
    }

    @Transactional(readOnly = true)
    public boolean hasTournamentRegistrations(Long id) {
        return registrationRepository.existsByPlayerId(id);
    }

    // Разрешено только для игроков без единой регистрации на турнир —
    // иначе физическое удаление рискует нарушить FK-ограничения других таблиц
    @Transactional
    public void eliminarJugador(Long id) {
        PlayerPadel player = playerRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Jugador no encontrado con ID: " + id));

        if (registrationRepository.existsByPlayerId(id)) {
            throw new IllegalStateException(
                    messageSource.getMessage("admin.players.error.has_registrations", null, LocaleContextHolder.getLocale()));
        }

        // Токены сброса пароля создаются независимо от регистраций на турниры
        // и не имеют ON DELETE CASCADE — без явного удаления заблокируют удаление игрока
        passwordResetTokens.revokeForPlayer(player.getId());

        try {
            playerRepository.delete(player);
        } catch (DataIntegrityViolationException e) {
            log.error("No se pudo eliminar el jugador {} por restricciones de integridad referencial: {}", id, e.getMessage());
            throw new IllegalStateException(
                    messageSource.getMessage("admin.players.error.delete_conflict", null, LocaleContextHolder.getLocale()));
        }

        log.info("Jugador eliminado con ID: {}", id);
    }

    @Transactional
    public boolean actualizarNombreJugador(Long id, String nombre, String apellido) {
        String firstName = nombre.strip().replaceAll("\\s+", " ");
        String lastName = apellido.strip().replaceAll("\\s+", " ");
        if (firstName.isBlank() || firstName.length() > 100 || lastName.length() > 100) {
            throw new IllegalArgumentException("Недопустимое имя или фамилия игрока");
        }
        var saved = profiles.findById(id);
        if (saved.isEmpty()) {
            return false;
        }
        var checked = playerNames.change(saved.orElseThrow().nombre(), saved.orElseThrow().apellido(), firstName, lastName);
        return playerRepository.actualizarNombre(id, checked.firstName(), checked.lastName()) == 1;
    }

    @Transactional
    public void actualizarLadoJugador(Long id, PlayingSide side) {
        var player = playerRepository.lockPlayers(List.of(id)).stream().findFirst().orElseThrow();
        player.setPlayingSide(side);
    }

    @Transactional
    public void actualizarNivelJugador(Long id, Nivel nivel) {
        PlayerPadel player = playerRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Jugador no encontrado con ID: " + id));
        player.setNivelJugador(nivel);
        playerRepository.save(player);
        log.info("Nivel actualizado para jugador con ID: {} -> {}", id, nivel);
    }

    @Transactional
    public void cambiarPassword(Long id, String nuevaPassword) {
        profiles.findById(id).orElseThrow(() -> new IllegalArgumentException("Jugador no encontrado con ID: " + id));
        profiles.updatePassword(id, passwordEncoder.encode(nuevaPassword));
        log.info("Изменён пароль профиля игрока {}", id);
    }

    // Выдача/перевыпуск временного пароля для гостевого аккаунта.
    // Можно вызывать многократно — каждый раз генерируется новый пароль, старый
    // перестаёт подходить. Новый хэш также заменяет заглушку в старых гостевых аккаунтах.
    @Transactional
    public String generarCredencialesInvitado(Long id) {
        PlayerPadel player = playerRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Jugador no encontrado con ID: " + id));
        if (!player.isGuestAccount()) {
            throw new IllegalStateException("El jugador no tiene un email de invitado");
        }
        String rawPassword = generarPasswordAleatoria();
        player.setPasswordHash(passwordEncoder.encode(rawPassword));
        playerRepository.save(player);
        log.info("Credenciales de invitado regeneradas para jugador con ID: {}", id);
        return rawPassword;
    }

    private String generarPasswordAleatoria() {
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    private String generarCodigoConfirmacion() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 20);
    }

    @Transactional(readOnly = true)
    public long contarJugadoresActivos() {
        return playerRepository.countByActivoTrue();
    }

    public Optional<PlayerPadel> getPlayerById(Long playerId) {
        return playerRepository.findById(playerId);
    }

    @Transactional(readOnly = true)
    public List<PlayerResponseDto> getRecentPlayers(int limit) {
        return profiles.findRecent(limit).stream()
                .map(playerMapper::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public boolean checkPassword(Long id, String rawPassword) {
        return profiles.findCredentialsById(id)
                .filter(login -> passwordEncoder.matches(rawPassword, login.passwordHash()))
                .isPresent();
    }

    @Transactional
    public void actualizarJugador(long id, PlayerProfiles.ProfileUpdate update) {
        if (profiles.findById(id).filter(saved -> Objects.equals(saved.telefono(), update.telefono())).isEmpty()) {
            phoneGuard.requireAvailable(update.telefono(), id);
        }
        profiles.updateWebProfile(id, update);
    }

    /**
     * Находит игрока по телефону (среди активных) либо создаёт нового «гостевого»
     * с адресом в формате {@link PlayerPadel#isGuestEmail} и с захэшированным паролем.
     * Не создаёт дубль профиля, если телефон
     * уже принадлежит активному игроку.
     */
    @Transactional
    public PlayerPadel resolverJugadorPorTelefonoOCrearInvitado(String nombre, String apellido, String telefono) {
        return playerRepository.findByTelefono(telefono)
                .filter(PlayerPadel::isActivo)
                .orElseGet(() -> crearJugadorInvitado(nombre, apellido, telefono));
    }

    @Transactional
    public PlayerPadel crearInvitadoParaPartidoHistorico(String nombre, String apellido) {
        String firstName = nombre.strip().replaceAll("\\s+", " ");
        String lastName = apellido.strip().replaceAll("\\s+", " ");
        if (firstName.isBlank() || firstName.length() > 100 || lastName.length() > 100) {
            throw new InvalidStateException("admin.playoff.participant.invalid_name");
        }
        String normalized = playerRepository.normalizeHistoricalGuestName((firstName + " " + lastName).strip());
        playerRepository.acquireContactLock("historical-guest:" + normalized);
        if (playerRepository.existsByHistoricalGuestName(normalized)) {
            throw new InvalidStateException("admin.playoff.participant.duplicate_name");
        }
        return crearJugadorInvitado(firstName, lastName, null);
    }

    private PlayerPadel crearJugadorInvitado(String nombre, String apellido, String telefono) {
        return crearJugadorInvitado(nombre, apellido, telefono, null, null);
    }

    /** Создаёт новый профиль; данные существующего игрока этим методом не обновляются. */
    @Transactional
    public PlayerPadel crearJugadorInvitado(String nombre, String apellido, String telefono,
                                            String telegram, PlayingSide playingSide) {
        var checked = playerNames.create(nombre, apellido);
        String email = "guest." + UUID.randomUUID() + "@1padel.guest";
        PlayerPadel player = PlayerPadel.builder()
                .nombre(checked.firstName())
                .apellido(checked.lastName())
                .telefono(telefono)
                .telegramUsername(telegram)
                .playingSide(playingSide)
                .email(email)
                .passwordHash(passwordEncoder.encode(generarPasswordAleatoria()))
                .emailConfirmado(true)
                .activo(true)
                .preferredLocale("es")
                // nivel_jugador — NOT NULL: координатор, добавляющий игрока в форме «Добавить
                // команду», уровень там не указывает — как и при регистрации через OAuth2
                // (см. OAuth2UserManagementService.createOrUpdateUser).
                .nivelJugador(Nivel.SIN_ESPECIFICAR)
                .build();
        PlayerPadel saved = playerRepository.save(player);
        log.info("Создан профиль гостевого игрока: ID={}", saved.getId());
        return saved;
    }

    @Transactional
    public PlayerProfiles.Profile crearPerfilInvitado(String nombre, String apellido, String telefono,
                                                     String telegram, PlayingSide playingSide) {
        var saved = crearJugadorInvitado(nombre, apellido, telefono, telegram, playingSide);
        return profiles.findById(saved.getId()).orElseThrow();
    }

    @Transactional(readOnly = true)
    public Optional<PlayerPadel> findByTelefono(String telefono) {
        return playerRepository.findByTelefono(telefono);
    }

    @Transactional(readOnly = true)
    public boolean existsByTelefono(String telefono) {
        return playerRepository.existsByTelefono(telefono);
    }

    @Transactional(readOnly = true)
    public boolean existsByEmail(String email) {
        return profiles.existsByEmail(email);
    }

    @Transactional(readOnly = true)
    public boolean existsByTelegramUsername(String telegramUsername) {
        return profiles.existsByTelegramUsername(telegramUsername);
    }

    @Transactional
    public PlayerPadel save(PlayerPadel player) {
        if (player.getId() == null) {
            var checked = playerNames.create(player.getNombre(), player.getApellido());
            player.setNombre(checked.firstName());
            player.setApellido(checked.lastName());
            player.setFechaRegistro(LocalDateTime.now());
        }
        requireAvailableChangedPhone(player);
        return playerRepository.save(player);
    }

    private void requireAvailableChangedPhone(PlayerPadel player) {
        if (player.getId() == null || playerRepository.findById(player.getId())
                .filter(saved -> Objects.equals(saved.getTelefono(), player.getTelefono())).isEmpty()) {
            phoneGuard.requireAvailable(player.getTelefono(), player.getId());
        }
    }

    public Optional<PlayerPadel> findByTelegramUsername(String telegramUsername) {
        return playerRepository.findByTelegramUsername(telegramUsername);
    }

    @Transactional(readOnly = true)
    public long authenticatedPlayerIdForTournament(Authentication authentication) {
        return profiles.findById(AccountService.authenticatedPlayerId(authentication))
                .filter(PlayerProfiles.Profile::activo)
                .map(PlayerProfiles.Profile::id)
                .orElseThrow(() -> new AccountException(HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED"));
    }

    @Override
    @Transactional
    public Participant resolveGuest(String firstName, String lastName, String phone) {
        return resolverJugadorPorTelefonoOCrearInvitado(firstName, lastName, phone);
    }

    @Override
    @Transactional
    public Participant createHistoricalGuest(String firstName, String lastName) {
        return crearInvitadoParaPartidoHistorico(firstName, lastName);
    }
}
