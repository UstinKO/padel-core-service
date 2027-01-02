package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.PlayerPasswordReset;
import com.padle.core.padelcoreservice.dto.PasswordResetConfirm;
import com.padle.core.web.player.PlayerPasswordRecovery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class PasswordResetService implements PlayerPasswordRecovery {
    private final PlayerPasswordReset resets;

    public boolean requestPasswordReset(String email) {
        return resets.requestPasswordReset(email);
    }

    public boolean requestPasswordReset(String email, Optional<String> destination) {
        return resets.requestPasswordReset(email, destination);
    }

    public boolean validateToken(String token) {
        return resets.validateToken(token);
    }

    public boolean resetPassword(PasswordResetConfirm request) {
        return resets.resetPassword(request.getToken(), request.getNewPassword(), request.getConfirmPassword());
    }

    public void cleanExpiredTokens() {
        resets.cleanExpiredTokens();
    }

    public static String maskToken(String token) { return "***"; }
}
