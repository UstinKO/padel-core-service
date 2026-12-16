package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.dto.PasswordResetConfirm;
import com.padle.core.padelcoreservice.security.AccountDestination;
import com.padle.core.web.player.PasswordResetActions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
@RequiredArgsConstructor
@Slf4j
class PasswordResetWebAdapter implements PasswordResetActions {
    private final PasswordResetService resets;

    @Override
    public boolean request(String email) {
        log.info("Solicitud de reset para email: {}", email);
        return resets.requestPasswordReset(email);
    }

    @Override
    public boolean validate(String token) {
        log.info("Mostrando formulario para nuevo password con token: {}", PasswordResetService.maskToken(token));
        return resets.validateToken(token);
    }

    @Override
    public boolean confirm(String token, String newPassword, String confirmPassword) {
        log.info("Confirmando reset de password");
        var request = new PasswordResetConfirm();
        request.setToken(token);
        request.setNewPassword(newPassword);
        request.setConfirmPassword(confirmPassword);
        return resets.resetPassword(request);
    }

    @Override
    public Optional<String> safeDestination(String destination) {
        return AccountDestination.safe(destination);
    }
}
