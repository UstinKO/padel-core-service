package com.padle.core.padelcoreservice.marketing;

import com.padle.core.application.marketing.MetaBrowserSettings;
import com.padle.core.application.registration.MarketingEvents;
import com.padle.core.application.registration.MarketingEvents.BrowserEvent;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MarketingOutbox {
    private final MarketingEvents events;
    private final MetaBrowserSettings settings;
    private final MarketingContextService context;

    @Transactional(readOnly = true)
    public List<BrowserEvent> browserEvents(HttpServletRequest request) {
        if (!settings.browserEnabled() || !MarketingPolicy.hasConsent(request)) {
            return List.of();
        }
        return context.visitorId(request)
                .map(id -> events.browserEvents(id, settings.testMode()))
                .orElseGet(List::of);
    }

    @Transactional
    public void acknowledge(UUID eventId, HttpServletRequest request) {
        if (settings.browserEnabled() && MarketingPolicy.hasConsent(request)) {
            context.visitorId(request).ifPresent(id -> events.acknowledge(eventId, id));
        }
    }
}
