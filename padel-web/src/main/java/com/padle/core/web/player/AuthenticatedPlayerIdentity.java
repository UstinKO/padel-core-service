package com.padle.core.web.player;

import java.util.Optional;
import org.springframework.security.core.Authentication;

public interface AuthenticatedPlayerIdentity {
    record Player(Long id, String name) {}
    Optional<Player> find(Authentication authentication);
}
