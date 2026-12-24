package com.padle.core.padelcoreservice.security;

import com.padle.core.padelcoreservice.util.SecurityUtils;
import com.padle.core.web.player.AuthenticatedPlayerIdentity;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class AuthenticatedPlayerIdentityAdapter implements AuthenticatedPlayerIdentity {
    public Optional<Player> find(Authentication authentication) {
        return Optional.ofNullable(authentication).map(Authentication::getPrincipal)
                .flatMap(SecurityUtils::playerPrincipal)
                .map(player -> new Player(player.getId(), player.getNombreCompleto()));
    }
}
