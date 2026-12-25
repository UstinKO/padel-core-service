package com.padle.core.padelcoreservice.marketing;

import com.padle.core.application.marketing.AttributionVisits;
import com.padle.core.application.marketing.MarketingAttribution;
import com.padle.core.application.marketing.MetaAttribution;
import com.padle.core.application.marketing.MetaBrowserSettings;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.consent.MarketingConsentRevocation;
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
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MarketingContextService implements MarketingConsentRevocation, MarketingAttribution {
    static final String COOKIE = "meta_visitor";
    private final MetaAttribution visitors;
    private final AttributionVisits visits;
    private final MetaBrowserSettings settings;
    private final InternalAttributionService attribution;

    @Transactional
    public Identity capture(Capture capture, HttpServletRequest request, HttpServletResponse response) {
        if (!settings.browserEnabled() || !MarketingPolicy.hasConsent(request)
                || MarketingPolicy.publicPath(capture.path()).isEmpty()) {
            return new Identity("", "");
        }
        UUID id = visitorId(request).orElseGet(UUID::randomUUID);
        var identity = visits.captureMeta(id, capture);
        if (identity.isEmpty()) return new Identity("", "");
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, id.toString())
                .httpOnly(true).secure(request.isSecure()).sameSite("Lax").path("/")
                .maxAge(Duration.ofDays(90)).build().toString());
        return identity.orElseThrow();
    }

    Optional<UUID> currentVisitor() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                && MarketingPolicy.hasConsent(attributes.getRequest())
                && attributes.getRequest().getRequestURI().matches("/players/tournaments/[0-9]+/register|/api/tournaments/double/.*")
                && !(Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
                    .map(authentication -> authentication.getPrincipal()).orElse("") instanceof Owner)) {
            return visitorId(attributes.getRequest());
        }
        return Optional.empty();
    }

    Optional<UUID> visitorId(HttpServletRequest request) {
        return MarketingPolicy.cookie(request, COOKIE)
                .filter(value -> value.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
                .map(UUID::fromString)
                .filter(visitors::isActive);
    }

    @Override
    @Transactional
    public void revoke(HttpServletRequest request, HttpServletResponse response) {
        attribution.revoke(request, response);
        visitorId(request).ifPresent(visitors::revoke);
        for (String name : new String[]{COOKIE, "_fbp", "_fbc"}) {
            response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(name, "").path("/")
                    .httpOnly(name.equals(COOKIE)).secure(request.isSecure()).sameSite("Lax").maxAge(0).build().toString());
        }
    }

    @Transactional
    public void expire() {
        visitors.expire();
    }
}
