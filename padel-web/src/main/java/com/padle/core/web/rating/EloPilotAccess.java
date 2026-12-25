package com.padle.core.web.rating;

import com.padle.core.web.admin.RatingFeedbackHeaders;
import com.padle.core.web.player.AuthenticatedPlayerIdentity;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class EloPilotAccess implements RatingFeedbackHeaders {
    private final EloPilotSettings properties;
    private final AuthenticatedPlayerIdentity identity;

    @Value("${app.rating.pilot.all-players:false}")
    private boolean allPlayers;

    public boolean enabled() {
        return properties.enabled();
    }

    public boolean allows(Authentication authentication, Map<Long, Long> aliases) {
        return properties.enabled() && Optional.ofNullable(authentication)
                .filter(Authentication::isAuthenticated)
                .filter(auth -> auth.getAuthorities().stream().anyMatch(role -> "ROLE_PLAYER".equals(role.getAuthority())))
                .flatMap(identity::find)
                .map(AuthenticatedPlayerIdentity.Player::id)
                .map(id -> aliases.getOrDefault(id, id))
                .filter(id -> allPlayers || properties.playerIds().contains(id))
                .isPresent();
    }

    public void protectResponse(HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        response.addHeader("Vary", "Cookie");
        response.addHeader("Vary", "Authorization");
    }
}
