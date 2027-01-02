package com.padle.core.web.player;

import jakarta.servlet.http.HttpServletRequest;

public interface RegistrationAttempts {
    String extractIp(HttpServletRequest request);

    void markRegistrationFailed(String ip);
}
