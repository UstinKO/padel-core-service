package com.padle.core.web.player;

import java.util.Optional;

public interface PasswordResetActions {
    boolean request(String email);

    boolean validate(String token);

    boolean confirm(String token, String newPassword, String confirmPassword);

    Optional<String> safeDestination(String destination);
}
