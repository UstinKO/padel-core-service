package com.padle.core.padelcoreservice.marketing;

import com.padle.core.application.marketing.AttributionVisits;
import com.padle.core.application.marketing.InternalAttribution;
import com.padle.core.web.player.AuthenticatedPlayerIdentity;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InternalAttributionService {
    static final String COOKIE = "padel_attribution";
    private final InternalAttribution visitors;
    private final AttributionVisits visits;

    private final AuthenticatedPlayerIdentity identity;

    Optional<Long> playerId() {
        return identity.find(SecurityContextHolder.getContext().getAuthentication())
                .map(AuthenticatedPlayerIdentity.Player::id);
    }

    Optional<UUID> visitorId(HttpServletRequest request) {
        return MarketingPolicy.cookie(request, COOKIE)
                .filter(value -> value.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
                .map(UUID::fromString)
                .filter(id -> visitors.isActiveFor(id, playerId().orElse(-1L)));
    }

    @Transactional
    public void capture(MarketingContextService.Capture capture, HttpServletRequest request,
                        HttpServletResponse response) {
        if (!MarketingPolicy.hasConsent(request) || MarketingPolicy.publicPath(capture.path()).isEmpty()) {
            return;
        }
        UUID id = visitorId(request).orElseGet(UUID::randomUUID);
        long remaining = visits.captureInternal(id, capture, playerId());
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, id.toString())
                .httpOnly(true).secure(request.isSecure()).sameSite("Lax").path("/")
                .maxAge(Duration.ofSeconds(remaining)).build().toString());
    }

    @Transactional
    public void revoke(HttpServletRequest request, HttpServletResponse response) {
        MarketingPolicy.cookie(request, COOKIE)
                .filter(value -> value.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
                .map(UUID::fromString).ifPresent(visitors::revokeVisitor);
        playerId().ifPresent(visitors::revokePlayer);
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, "").path("/")
                .httpOnly(true).secure(request.isSecure()).sameSite("Lax").maxAge(0).build().toString());
    }

    @Transactional
    public void expire() {
        visitors.expire();
    }
}
