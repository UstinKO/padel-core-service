package com.padle.core.padelcoreservice.service;

import com.padle.core.web.admin.SignedInPlayer;

import com.padle.core.web.player.PlayerProfileResponse;
import com.padle.core.padelcoreservice.dto.RegistroRequestDto;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.mapper.AccountMapper;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AccountService implements SignedInPlayer {
    private final PlayerProfiles profiles;
    private final PlayerRegistrationService registration;
    private final PlayerPhoneGuard phoneGuard;
    private final AccountMapper mapper;
    private final PasswordEncoder passwords;

    public PlayerProfileResponse profile(Authentication authentication) {
        return mapper.profile(player(authentication));
    }

    public Profile player(Authentication authentication) {
        return profiles.findById(authenticatedPlayerId(authentication))
                .filter(Profile::activo)
                .orElseThrow(() -> new AccountException(HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED"));
    }

    static Long authenticatedPlayerId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated())
            throw new AccountException(HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED");
        if (!(authentication.getPrincipal() instanceof PlayerPrincipal player))
            throw new AccountException(HttpStatus.FORBIDDEN, "PLAYER_REQUIRED");
        return player.getId();
    }

    @Transactional
    public void register(RegistroRequestDto request) {
        request.setNombre(request.getNombre().strip());
        request.setApellido(request.getApellido().strip());
        request.setEmail(request.getEmail().strip());
        request.setTelefono(normalize(request.getTelefono()));
        request.setTelegramUsername(telegram(request.getTelegramUsername()));
        if (!request.passwordsMatch()) invalid("PASSWORD_MISMATCH", "confirmPassword");
        duplicates(request.getEmail(), request.getTelegramUsername(), Optional.empty());
        registration.register(request);
    }

    @Transactional
    public PlayerProfileResponse update(Authentication authentication, PlayerProfiles.ProfileUpdate input) {
        var player = player(authentication);
        var request = new PlayerProfiles.ProfileUpdate(input.nombre().strip(), input.apellido().strip(), input.email().strip(),
                normalize(input.telefono()), telegram(input.telegramUsername()), input.nivelJugador(), input.preferredLocale());
        if (!Nivel.isPlayerLevel(request.nivelJugador())) invalid("INVALID_FIELD", "nivelJugador");
        if (request.telefono() == null && request.telegramUsername() == null) invalid("CONTACT_REQUIRED", "telefono", "telegramUsername");
        if (!player.isGuestAccount() && !player.email().equals(request.email())) invalid("EMAIL_IMMUTABLE", "email");
        duplicates(request.email(), request.telegramUsername(), Optional.of(player));
        if (!Objects.equals(player.telefono(), request.telefono())) {
            phoneGuard.requireAvailable(request.telefono(), player.id());
        }
        return mapper.profile(profiles.update(player.id(), request));
    }

    @Transactional
    public void updateLevel(Authentication authentication, Nivel nivel) {
        var player = player(authentication);
        if (!Nivel.isPlayerLevel(nivel)) invalid("INVALID_FIELD", "nivelJugador");
        if (!profiles.updateActiveLevel(player.id(), nivel, LocalDateTime.now()))
            throw new AccountException(HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED");
    }

    @Transactional
    public void changePassword(Authentication authentication, PlayerProfiles.PasswordChange request) {
        var login = profiles.findCredentialsById(authenticatedPlayerId(authentication))
                .filter(credentials -> credentials.profile().activo())
                .orElseThrow(() -> new AccountException(HttpStatus.UNAUTHORIZED, "SESSION_REQUIRED"));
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
        throw new AccountException(HttpStatus.UNPROCESSABLE_ENTITY, code, fields);
    }
}
