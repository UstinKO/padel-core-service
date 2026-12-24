package com.padle.core.padelcoreservice.service;

import com.padle.core.web.player.PlayerSignup;

import com.padle.core.application.identity.PlayerSignupCommand;
import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.padelcoreservice.dto.RegistroRequestDto;
import com.padle.core.padelcoreservice.mapper.PlayerMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Slf4j
public class PlayerRegistrationService implements PlayerSignup {
    private final PlayerSignupCommand signup;
    private final PlayerMapper playerMapper;
    private final PasswordEncoder passwordEncoder;
    private final MessageSource messageSource;

    public PlayerResponseDto register(RegistroRequestDto request) {
        try {
            var player = signup.register(request.getEmail(), request.getTelefono(), request.getTelegramUsername(),
                    request.passwordsMatch(), () -> playerMapper.toRegistration(request,
                            passwordEncoder.encode(request.getPassword()), LocalDateTime.now()));
            log.info("Зарегистрирован профиль игрока {}", player.id());
            return playerMapper.toResponse(player);
        } catch (PlayerSignupCommand.Duplicate failure) {
            throw new IllegalArgumentException(messageSource.getMessage(failure.getMessage(), null,
                    LocaleContextHolder.getLocale()));
        }
    }
}
