package com.padle.core.application.identity;

import com.padle.core.application.tournament.Nivel;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

public interface PlayerProfiles {

    long countActive();

    List<Profile> findRecent(int limit);

    Optional<Profile> findById(Long id);

    Optional<Nivel> findLevel(Long id);

    Optional<Profile> findByEmail(String email);

    Optional<Login> findForLogin(String email);

    Optional<Login> findCredentialsById(Long id);

    boolean existsActiveByIdentity(PlayerIdentity identity);

    boolean isMerged(long playerId);

    boolean existsByEmail(String email);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByTelegramUsername(String username);

    Login create(NewPlayer player);

    Profile createUnconfirmed(NewPlayer player);

    Optional<EmailConfirmation> confirmEmail(String code);

    Login linkOAuth(Long id, String provider, LocalDateTime confirmedAt);

    Profile update(Long id, ProfileUpdate update);

    void updateWebProfile(Long id, ProfileUpdate update);

    boolean updateActiveLevel(Long id, Nivel nivel, LocalDateTime updatedAt);

    void updatePassword(Long id, String passwordHash);

    record Profile(Long id, String nombre, String apellido, String email, String telefono,
                   String telegramUsername, Nivel nivelJugador, String preferredLocale,
                   boolean oauth2User, PlayingSide playingSide, boolean activo, boolean emailConfirmado,
                   LocalDateTime fechaRegistro, LocalDateTime fechaActualizacion, LocalDateTime fechaConfirmacionEmail) {
        public boolean isGuestAccount() {
            return PlayerIdentity.isGuestEmail(email);
        }

        public boolean hasValidContact() {
            return PlayerContacts.hasValidContact(telefono, telegramUsername);
        }

        public String getNombreCompleto() {
            return nombre + " " + apellido;
        }

        public Locale locale() {
            return Optional.ofNullable(preferredLocale).filter(Set.of("es", "ru", "en")::contains)
                    .map(Locale::forLanguageTag).orElse(Locale.forLanguageTag("es"));
        }
    }

    record EmailConfirmation(Profile profile, boolean changed) {}

    record ProfileUpdate(String nombre, String apellido, String email, String telefono,
                         String telegramUsername, Nivel nivelJugador, String preferredLocale) {}

    record PasswordChange(String currentPassword, String newPassword, String confirmPassword) {}

    record NewPlayer(String nombre, String apellido, String email, String telefono, String telegramUsername,
                     Nivel nivelJugador, String preferredLocale, PlayingSide playingSide, String passwordHash,
                     LocalDateTime confirmedAt, boolean oauth2User, String provider, LocalDateTime passwordChangedAt) {
        @Override
        public String toString() {
            return "NewPlayer";
        }
    }

    record Login(Profile profile, String passwordHash) {
        @Override
        public String toString() {
            return "Login[playerId=" + profile.id() + "]";
        }
    }
}
