package com.padle.core.padelcoreservice.marketing;

import com.padle.core.application.marketing.MetaAttribution;
import com.padle.core.application.marketing.MetaBrowserSettings;
import com.padle.core.application.marketing.MetaExternalId;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.consent.MarketingConsentRevocation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MarketingContextService implements MarketingConsentRevocation {
    static final String COOKIE = "meta_visitor";
    private final MetaAttribution visitors;
    private final ObjectMapper json;
    private final MetaBrowserSettings settings;
    private final InternalAttributionService attribution;

    public record Utm(String source, String medium, String campaign, String content, String term) {
        Utm sanitized() {
            return new Utm(MarketingPolicy.campaignLabel(source), MarketingPolicy.campaignLabel(medium),
                    MarketingPolicy.campaignLabel(campaign), MarketingPolicy.campaignLabel(content),
                    MarketingPolicy.campaignLabel(term));
        }

        boolean present() {
            return !source.isBlank() || !medium.isBlank() || !campaign.isBlank() || !content.isBlank() || !term.isBlank();
        }
    }

    public record Capture(Utm utm, String fbclid, String path, String fbp) { }
    public record Identity(String externalId, String fbc) { }
    public record Touch(Utm utm, Instant capturedAt) { }

    @Transactional
    public Identity capture(Capture capture, HttpServletRequest request, HttpServletResponse response) {
        if (!settings.browserEnabled() || !MarketingPolicy.hasConsent(request)
                || MarketingPolicy.publicPath(capture.path()).isEmpty()) {
            return new Identity("", "");
        }
        UUID id = visitorId(request).orElseGet(UUID::randomUUID);
        if (!visitors.registerAndLock(id)) {
            return new Identity("", "");
        }
        Utm utm = Optional.ofNullable(capture.utm()).orElse(new Utm(null, null, null, null, null)).sanitized();
        Optional<String> click = Optional.ofNullable(capture.fbclid())
                .filter(value -> value.matches("[A-Za-z0-9_-]{1,200}"));
        String touch = utm.present() || click.isPresent() ? json.writeValueAsString(new Touch(utm, Instant.now())) : null;
        String fbc = click.map(value -> "fb.1." + Instant.now().toEpochMilli() + "." + value).orElse(null);
        String fbp = Optional.ofNullable(capture.fbp())
                .filter(value -> value.matches("fb\\.[0-9]+\\.[0-9]{10,16}\\.[A-Za-z0-9_-]{1,80}"))
                .orElse(null);
        String storedFbc = visitors.recordVisit(id, touch, fbc, fbp);
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, id.toString())
                .httpOnly(true).secure(request.isSecure()).sameSite("Lax").path("/")
                .maxAge(Duration.ofDays(90)).build().toString());
        return new Identity(MetaExternalId.forVisitor(id), storedFbc);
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

    @Scheduled(fixedDelay = 86400000, initialDelay = 60000)
    @Transactional
    public void expire() {
        visitors.expire();
    }
}
