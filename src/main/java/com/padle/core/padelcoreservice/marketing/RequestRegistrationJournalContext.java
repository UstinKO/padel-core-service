package com.padle.core.padelcoreservice.marketing;

import com.padle.core.application.marketing.MetaBrowserSettings;
import com.padle.core.application.registration.RegistrationJournalContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
class RequestRegistrationJournalContext implements RegistrationJournalContext {
    private final MetaBrowserSettings settings;
    private final MarketingContextService context;
    private final AttributionRegistrationJournal attribution;

    @Override
    public boolean browserEnabled() {
        return settings.browserEnabled();
    }

    @Override
    public boolean testMode() {
        return settings.testMode();
    }

    @Override
    public Optional<UUID> currentVisitor() {
        return context.currentVisitor();
    }

    @Override
    public void registrationRecorded(long registrationId) {
        attribution.registration(registrationId);
    }
}
