package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.playoff.TeamPlayoffParticipants;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.Participant;
import com.padle.core.application.conduct.playoff.TeamPlayoffWrites;
import com.padle.core.application.identity.PasswordResetTokens;
import com.padle.core.application.identity.PlayerAdministration;
import com.padle.core.application.identity.PlayerContacts;
import com.padle.core.application.identity.PlayerProfileChanges;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.mapper.PlayerMapper;
import com.padle.core.web.admin.AdminPlayers;
import com.padle.core.web.player.PublicPlayerProfiles;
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
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class PlayerService implements TeamPlayoffParticipants, AdminPlayers, PlayerProfileChanges, PublicPlayerProfiles {

    private final TeamPlayoffWrites playoff;
    private final PlayerAdministration administration;
    private final PlayerContacts contacts;
    private final PlayerProfiles profiles;
    private final PlayerDirectoryService directory;
    private final PlayerPhoneGuard phoneGuard;
    private final PlayerMapper playerMapper;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final PairRegistrations pairs;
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
        for (var partner : pairs.activeDoublesForPlayer(playerId)) {
            if (partner.getStatus() != RegistrationStatus.PENDING_PARTNER) continue;
            var status = partner.getPosition() == null ? RegistrationStatus.WAITLIST : RegistrationStatus.CONFIRMED;
            pairs.setStatus(partner.getId(), status);
            partner.setStatus(status);
            if (partner.getMainPlayerId() != null) {
                pairs.forPlayer(partner.getTournament().id(), partner.getMainPlayerId()).ifPresent(main -> {
                    pairs.setStatus(main.getId(), status);
                    main.setStatus(status);
                    tournamentNotifications.sendPairRegistrationEmails(main.view(), partner.view(), main.getTournament());
                });
            }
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
        return administration.hasRegistration(id);
    }

    // Разрешено только для игроков без единой регистрации на турнир —
    // иначе физическое удаление рискует нарушить FK-ограничения других таблиц
    @Transactional
    public void eliminarJugador(Long id) {
        var player = profiles.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Jugador no encontrado con ID: " + id));

        if (administration.hasRegistration(id)) {
            throw new IllegalStateException(
                    messageSource.getMessage("admin.players.error.has_registrations", null, LocaleContextHolder.getLocale()));
        }

        // Токены сброса пароля создаются независимо от регистраций на турниры
        // и не имеют ON DELETE CASCADE — без явного удаления заблокируют удаление игрока
        passwordResetTokens.revokeForPlayer(player.id());

        try {
            administration.delete(id);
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
        return administration.rename(id, firstName, lastName);
    }

    @Transactional
    public void actualizarLadoJugador(Long id, PlayingSide side) {
        administration.setSide(id, side);
    }

    @Transactional
    public void actualizarNivelJugador(Long id, Nivel nivel) {
        if (!administration.setLevel(id, nivel)) {
            throw new IllegalArgumentException("Jugador no encontrado con ID: " + id);
        }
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
        var player = profiles.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Jugador no encontrado con ID: " + id));
        if (!player.isGuestAccount()) {
            throw new IllegalStateException("El jugador no tiene un email de invitado");
        }
        String rawPassword = generarPasswordAleatoria();
        profiles.updatePassword(id, passwordEncoder.encode(rawPassword));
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
        return profiles.countActive();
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
     * с адресом в формате {@link com.padle.core.application.identity.PlayerIdentity#isGuestEmail} и с захэшированным паролем.
     * Не создаёт дубль профиля, если телефон
     * уже принадлежит активному игроку.
     */
    private PlayerProfiles.Profile resolverJugadorPorTelefonoOCrearInvitado(String nombre, String apellido, String telefono) {
        return contacts.findByTelefono(telefono)
                .filter(PlayerProfiles.Profile::activo)
                .orElseGet(() -> crearJugadorInvitado(nombre, apellido, telefono));
    }

    private PlayerProfiles.Profile crearInvitadoParaPartidoHistorico(String nombre, String apellido) {
        String firstName = nombre.strip().replaceAll("\\s+", " ");
        String lastName = apellido.strip().replaceAll("\\s+", " ");
        if (firstName.isBlank() || firstName.length() > 100 || lastName.length() > 100) {
            throw new InvalidStateException("admin.playoff.participant.invalid_name");
        }
        if (administration.lockHistoricalNameAndCheckExists((firstName + " " + lastName).strip())) {
            throw new InvalidStateException("admin.playoff.participant.duplicate_name");
        }
        return crearJugadorInvitado(firstName, lastName, null);
    }

    private PlayerProfiles.Profile crearJugadorInvitado(String nombre, String apellido, String telefono) {
        return crearPerfilInvitado(nombre, apellido, telefono, null, null);
    }

    /** Создаёт новый профиль; данные существующего игрока этим методом не обновляются. */
    @Transactional
    public PlayerProfiles.Profile crearPerfilInvitado(String nombre, String apellido, String telefono,
                                                      String telegram, PlayingSide playingSide) {
        String email = "guest." + UUID.randomUUID() + "@1padel.guest";
        var guest = new PlayerProfiles.NewPlayer(nombre, apellido, email, telefono, telegram, Nivel.SIN_ESPECIFICAR,
                "es", playingSide, passwordEncoder.encode(generarPasswordAleatoria()), null, false, null, null);
        var saved = profiles.create(guest).profile();
        log.info("Создан профиль гостевого игрока: ID={}", saved.id());
        return saved;
    }

    @Transactional(readOnly = true)
    public boolean existsByEmail(String email) {
        return profiles.existsByEmail(email);
    }

    @Transactional(readOnly = true)
    public boolean existsByTelegramUsername(String telegramUsername) {
        return profiles.existsByTelegramUsername(telegramUsername);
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
        return participant(resolverJugadorPorTelefonoOCrearInvitado(firstName, lastName, phone));
    }

    @Override
    @Transactional
    public Participant createHistoricalGuest(String firstName, String lastName) {
        return participant(crearInvitadoParaPartidoHistorico(firstName, lastName));
    }
    private Participant participant(PlayerProfiles.Profile player) {
        return playoff.participant(player.id()).orElseThrow();
    }

}
