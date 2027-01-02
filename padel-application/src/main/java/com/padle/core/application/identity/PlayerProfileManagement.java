package com.padle.core.application.identity;

import com.padle.core.application.conduct.playoff.TeamPlayoffState.Participant;
import com.padle.core.application.conduct.playoff.TeamPlayoffWrites;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Nivel;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@RequiredArgsConstructor
public class PlayerProfileManagement {
    private static final System.Logger LOG = System.getLogger(PlayerProfileManagement.class.getName());
    public interface Credentials {
        String encode(String raw);
        boolean matches(String raw, String encoded);
    }

    public interface Notices {
        void welcome(PlayerProfiles.Profile player);
        void pairRegistered(com.padle.core.application.registration.TournamentRegistrations.View main,
                            com.padle.core.application.registration.TournamentRegistrations.View partner,
                            com.padle.core.application.tournament.TournamentCard tournament);
    }

    public static final class InvalidGuest extends IllegalStateException {
        public InvalidGuest(String message) { super(message); }
    }


    private final TeamPlayoffWrites playoff;
    private final PlayerAdministration administration;
    private final PlayerContacts contacts;
    private final PlayerProfiles profiles;
    private final AvailablePlayerPhone phoneGuard;
    private final Credentials passwordEncoder;
    private final Notices notices;
    private final PairRegistrations pairs;
    private final java.util.function.Function<String, String> translate;
    private final PasswordResetTokens passwordResetTokens;
    private final PlayerNamePolicy playerNames;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Transactional
    public PlayerProfiles.Profile confirmarEmail(String codigoConfirmacion) {
        LOG.log(System.Logger.Level.INFO, "🔍 Buscando jugador con código: {0}", codigoConfirmacion);

        var confirmation = profiles.confirmEmail(codigoConfirmacion)
                .orElseThrow(() -> {
                    LOG.log(System.Logger.Level.ERROR, "❌ Código de confirmación inválido: {0}", codigoConfirmacion);
                    return new IllegalArgumentException("Código de confirmación inválido");
                });

        var player = confirmation.profile();
        if (!confirmation.changed()) {
            LOG.log(System.Logger.Level.WARNING, "⚠️ El email ya estaba confirmado para: {0}", player.email());
            throw new IllegalArgumentException("El email ya está confirmado");
        }

        LOG.log(System.Logger.Level.INFO, "✅ Email confirmado para jugador con ID: {0}", player.id());

        // После подтверждения email, обновляем статус регистрации для парных турниров
        updateDoubleRegistrationStatusAfterEmailConfirm(player.id());

        // Enviar email de bienvenida (opcional)
        try {
            notices.welcome(player);
        } catch (Exception e) {
            LOG.log(System.Logger.Level.ERROR, "❌ Error al enviar email de bienvenida: {0}", e.getMessage());
        }

        return player;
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
                    notices.pairRegistered(main.view(), partner.view(), main.getTournament());
                });
            }
        }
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
                    translate.apply("admin.players.error.has_registrations"));
        }

        // Токены сброса пароля создаются независимо от регистраций на турниры
        // и не имеют ON DELETE CASCADE — без явного удаления заблокируют удаление игрока
        passwordResetTokens.revokeForPlayer(player.id());

        try {
            administration.delete(id);
        } catch (PlayerAdministration.DeleteConflict e) {
            LOG.log(System.Logger.Level.ERROR, "No se pudo eliminar el jugador {0} por restricciones de integridad referencial: {1}", id, e.getMessage());
            throw new IllegalStateException(
                    translate.apply("admin.players.error.delete_conflict"));
        }

        LOG.log(System.Logger.Level.INFO, "Jugador eliminado con ID: {0}", id);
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
        var profile = saved.orElseThrow();
        var checked = playerNames.change(profile.nombre(), profile.apellido(), firstName, lastName);
        return administration.rename(id, checked.firstName(), checked.lastName());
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
        LOG.log(System.Logger.Level.INFO, "Nivel actualizado para jugador con ID: {0} -> {1}", id, nivel);
    }

    @Transactional
    public void cambiarPassword(Long id, String nuevaPassword) {
        profiles.findById(id).orElseThrow(() -> new IllegalArgumentException("Jugador no encontrado con ID: " + id));
        profiles.updatePassword(id, passwordEncoder.encode(nuevaPassword));
        LOG.log(System.Logger.Level.INFO, "Изменён пароль профиля игрока {0}", id);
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
        LOG.log(System.Logger.Level.INFO, "Credenciales de invitado regeneradas para jugador con ID: {0}", id);
        return rawPassword;
    }

    private String generarPasswordAleatoria() {
        byte[] randomBytes = new byte[32];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    @Transactional(readOnly = true)
    public long contarJugadoresActivos() {
        return profiles.countActive();
    }

    @Transactional(readOnly = true)
    public List<PlayerProfiles.Profile> getRecentPlayers(int limit) {
        return profiles.findRecent(limit);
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
            throw new InvalidGuest("admin.playoff.participant.invalid_name");
        }
        if (administration.lockHistoricalNameAndCheckExists((firstName + " " + lastName).strip())) {
            throw new InvalidGuest("admin.playoff.participant.duplicate_name");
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
        LOG.log(System.Logger.Level.INFO, "Создан профиль гостевого игрока: ID={0}", saved.id());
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

    @Transactional
    public Participant resolveGuest(String firstName, String lastName, String phone) {
        return participant(resolverJugadorPorTelefonoOCrearInvitado(firstName, lastName, phone));
    }

    @Transactional
    public Participant createHistoricalGuest(String firstName, String lastName) {
        return participant(crearInvitadoParaPartidoHistorico(firstName, lastName));
    }
    private Participant participant(PlayerProfiles.Profile player) {
        return playoff.participant(player.id()).orElseThrow();
    }

}
