package com.padle.core.application.identity;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.tournament.Nivel;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@RequiredArgsConstructor
public class PlayerAccountRules {
    private final PlayerProfiles profiles;
    private final AvailablePlayerPhone phoneGuard;
    private final Passwords passwords;

    public interface Passwords {
        boolean matches(String plain, String encoded);

        String encode(String plain);
    }

    public record Signup(String nombre, String apellido, String email, String telefono, String telegramUsername) {}

    public Signup prepareSignup(Signup input, String password, String confirmation) {
        var request = new Signup(input.nombre().strip(), input.apellido().strip(), input.email().strip(),
                normalize(input.telefono()), telegram(input.telegramUsername()));
        if (password == null || !password.equals(confirmation)) invalid("PASSWORD_MISMATCH", "confirmPassword");
        duplicates(request.email(), request.telegramUsername(), Optional.empty());
        return request;
    }

    @Transactional
    public Profile update(Profile player, PlayerProfiles.ProfileUpdate input) {
        var request = new PlayerProfiles.ProfileUpdate(input.nombre().strip(), input.apellido().strip(), input.email().strip(),
                normalize(input.telefono()), telegram(input.telegramUsername()), input.nivelJugador(), input.preferredLocale());
        if (!Nivel.isPlayerLevel(request.nivelJugador())) invalid("INVALID_FIELD", "nivelJugador");
        if (request.telefono() == null && request.telegramUsername() == null) invalid("CONTACT_REQUIRED", "telefono", "telegramUsername");
        if (!player.isGuestAccount() && !player.email().equals(request.email())) invalid("EMAIL_IMMUTABLE", "email");
        duplicates(request.email(), request.telegramUsername(), Optional.of(player));
        if (!Objects.equals(player.telefono(), request.telefono())) {
            phoneGuard.requireAvailable(request.telefono(), player.id());
        }
        return profiles.update(player.id(), request);
    }

    @Transactional
    public void updateLevel(Profile player, Nivel nivel) {
        if (!Nivel.isPlayerLevel(nivel)) invalid("INVALID_FIELD", "nivelJugador");
        if (!profiles.updateActiveLevel(player.id(), nivel, LocalDateTime.now()))
            throw new Rejected("SESSION_REQUIRED");
    }

    @Transactional
    public void changePassword(long playerId, PlayerProfiles.PasswordChange request) {
        var login = profiles.findCredentialsById(playerId)
                .filter(credentials -> credentials.profile().activo())
                .orElseThrow(() -> new Rejected("SESSION_REQUIRED"));
        if (!passwords.matches(request.currentPassword(), login.passwordHash())) invalid("CURRENT_PASSWORD_INVALID", "currentPassword");
        if (!request.newPassword().equals(request.confirmPassword())) invalid("PASSWORD_MISMATCH", "confirmPassword");
        profiles.updatePassword(login.profile().id(), passwords.encode(request.newPassword()));
    }

    private void duplicates(String email, String telegram, Optional<PlayerProfiles.Profile> current) {
        if (current.map(player -> !player.email().equals(email)).orElse(true) && profiles.existsByEmail(email))
            invalid("EMAIL_DUPLICATE", "email");
        if (telegram != null && current.map(player -> !telegram.equalsIgnoreCase(Objects.toString(player.telegramUsername(), ""))).orElse(true)
                && profiles.existsByTelegramUsername(telegram)) invalid("TELEGRAM_DUPLICATE", "telegramUsername");
    }

    private static String normalize(String value) {
        // JPA хранит отсутствующий контакт как SQL NULL.
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String telegram(String value) {
        var normalized = normalize(value);
        return normalized == null || normalized.startsWith("@") ? normalized : "@" + normalized;
    }

    private static void invalid(String code, String... fields) {
        throw new Rejected(code, fields);
    }

    public static final class Rejected extends RuntimeException {
        private final List<String> fields;

        private Rejected(String code, String... fields) {
            super(code);
            this.fields = List.of(fields);
        }

        public List<String> fields() {
            return fields;
        }
    }
}
