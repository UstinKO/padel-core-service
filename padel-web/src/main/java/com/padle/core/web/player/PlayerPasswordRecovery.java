package com.padle.core.web.player;

import com.padle.core.padelcoreservice.dto.PasswordResetConfirm;
import java.util.Optional;

public interface PlayerPasswordRecovery {
    boolean requestPasswordReset(String email, Optional<String> destination);

    boolean resetPassword(PasswordResetConfirm request);

    boolean validateToken(String token);
}
