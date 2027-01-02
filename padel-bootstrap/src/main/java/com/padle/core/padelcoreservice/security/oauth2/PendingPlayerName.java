package com.padle.core.padelcoreservice.security.oauth2;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.user.OAuth2User;

import java.io.Serial;
import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;

public record PendingPlayerName(String email, String provider, String firstName, String lastName,
                                Instant createdAt) implements OAuth2User, Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    public boolean expired() {
        return createdAt.plus(Duration.ofMinutes(15)).isBefore(Instant.now());
    }

    @Override
    public Map<String, Object> getAttributes() {
        return Map.of("email", email);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_OAUTH2_NAME_PENDING"));
    }

    @Override
    public String getName() {
        return email;
    }

    @Override
    public String toString() {
        return "PendingPlayerName";
    }
}
