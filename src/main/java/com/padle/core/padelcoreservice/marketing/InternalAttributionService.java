package com.padle.core.padelcoreservice.marketing;

import com.padle.core.application.marketing.InternalAttribution;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.util.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InternalAttributionService {
    static final String COOKIE = "padel_attribution";
    private final InternalAttribution visitors;
    private final ObjectMapper json;

    static Optional<Long> playerId() {
        return Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                .map(authentication -> authentication.getPrincipal())
                .flatMap(SecurityUtils::playerPrincipal).map(PlayerPrincipal::getId);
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
        visitors.register(id);
        var utm = Optional.ofNullable(capture.utm())
                .orElse(new MarketingContextService.Utm("", "", "", "", "")).sanitized();
        if (utm.present()) {
            String touch = json.writeValueAsString(new MarketingContextService.Touch(utm, Instant.now()));
            visitors.recordTouch(id, touch);
        }
        playerId().ifPresent(player -> visitors.bind(id, player));
        long remaining = visitors.remainingSeconds(id);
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

    @Scheduled(fixedDelay = 86400000, initialDelay = 120000)
    @Transactional
    public void expire() {
        visitors.expire();
    }
}
