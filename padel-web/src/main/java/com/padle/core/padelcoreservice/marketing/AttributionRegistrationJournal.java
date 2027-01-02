package com.padle.core.padelcoreservice.marketing;

import com.padle.core.application.marketing.RegistrationAttributionJournal;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Service
@RequiredArgsConstructor
@Slf4j
public class AttributionRegistrationJournal {
    private final InternalAttributionService context;
    private final RegistrationAttributionJournal journal;

    public void registration(Long registrationId) {
        Instant recordedAt = Instant.now();
        Optional<HttpServletRequest> request = currentRequest().filter(MarketingPolicy::hasConsent)
                .filter(value -> "POST".equals(value.getMethod()))
                .filter(value -> value.getRequestURI().matches(
                        "/players/tournaments/[0-9]+/register|/api/tournaments/double/.*"));
        Optional<Long> actor = request.flatMap(value -> context.playerId());
        Optional<UUID> visitor = request.filter(value -> actor.isPresent())
                .flatMap(value -> MarketingPolicy.cookie(value, InternalAttributionService.COOKIE))
                .filter(value -> value.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
                .map(UUID::fromString);
        journal.record(registrationId, actor, visitor, recordedAt);
    }

    private Optional<HttpServletRequest> currentRequest() {
        return Optional.ofNullable(RequestContextHolder.getRequestAttributes())
                .filter(ServletRequestAttributes.class::isInstance).map(ServletRequestAttributes.class::cast)
                .map(ServletRequestAttributes::getRequest);
    }

}
