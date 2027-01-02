package com.padle.core.web.player;

import org.springframework.security.core.userdetails.UserDetails;

public interface SessionTokens {
    String extractUsername(String token);

    String generateRefreshToken(UserDetails userDetails, Long userId);

    String generateToken(UserDetails userDetails, Long userId, String fullName);

    long getAccessTokenExpirationMs();

    boolean isRefreshToken(String token);

    boolean validateToken(String token, UserDetails userDetails);
}
