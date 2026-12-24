package com.padle.core.padelcoreservice.service;

import com.padle.core.web.player.PlayerSignup;

import com.padle.core.application.identity.PlayerContacts;
import com.padle.core.application.identity.PlayerIdentity;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.padelcoreservice.dto.RegistroRequestDto;
import com.padle.core.padelcoreservice.mapper.PlayerMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Slf4j
public class PlayerRegistrationService implements PlayerSignup {
    private final PlayerProfiles profiles;
    private final PlayerContacts contacts;
    private final PlayerPhoneGuard phoneGuard;
    private final PlayerMapper playerMapper;
    private final PasswordEncoder passwordEncoder;
    private final MessageSource messageSource;

    @Transactional
    public PlayerResponseDto register(RegistroRequestDto request) {
        if (!request.passwordsMatch()) {
            throw new IllegalArgumentException("Las contraseñas no coinciden");
        }
        phoneGuard.requireAvailable(request.getTelefono(), null);
        String email = request.getEmail();
        contacts.acquireContactLock("player-email:" + email.toLowerCase(Locale.ROOT));
        if (PlayerIdentity.isGuestEmail(email) || profiles.existsByEmailIgnoreCase(email)) {
            throw new IllegalArgumentException(duplicateMessage("registro.error.email.duplicate"));
        }
        var telegram = request.getTelegramUsername();
        if (telegram != null && !telegram.isBlank() && profiles.existsByTelegramUsername(telegram)) {
            throw new IllegalArgumentException(duplicateMessage("registro.error.telegram.duplicate"));
        }
        var registration = playerMapper.toRegistration(request, passwordEncoder.encode(request.getPassword()), LocalDateTime.now());
        var player = profiles.create(registration).profile();
        log.info("Зарегистрирован профиль игрока {}", player.id());
        return playerMapper.toResponse(player);
    }

    private String duplicateMessage(String key) {
        return messageSource.getMessage(key, null, LocaleContextHolder.getLocale());
    }
}
