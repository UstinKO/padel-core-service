package com.padle.core.web.telegram;

import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.admin.AdminTournamentAccess;
import com.padle.core.web.telegram.CampaignModels.Action;
import com.padle.core.web.telegram.CampaignModels.Prepare;
import com.padle.core.web.telegram.CampaignModels.Prepared;
import com.padle.core.web.telegram.CampaignModels.Translated;
import com.padle.core.web.telegram.CampaignModels.View;
import com.padle.core.web.telegram.TelegramAudienceModels.Audience;
import com.padle.core.web.telegram.TelegramAudienceModels.Preview;
import com.padle.core.web.telegram.TelegramAudienceModels.Selection;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TelegramMessageWebAdapter implements TelegramMessageAdministration {
    public interface Messages {
        Audience audience(Owner owner, Long eventId);
        Preview preview(Owner owner, Selection selection);
    }

    public interface Translations {
        Translated translate(Owner owner, Selection selection);
    }

    public interface Campaigns {
        Prepared prepare(Owner owner, Prepare request);
        List<View> history(Owner owner, Long eventId, int page);
        View get(Owner owner, UUID id);
        View confirm(Owner owner, UUID id);
        View test(Owner owner, UUID id, Action action);
        View retry(Owner owner, UUID id, Action action);
    }

    private final AdminTournamentAccess access;
    private final Messages messages;
    private final Translations translations;
    private final Campaigns campaigns;

    @Override
    public void assertGlobalAccess(Object principal) {
        if (!requireOwner(principal).isSuperAdmin()) {
            throw new AccessDeniedException("Общая аудитория доступна главному администратору");
        }
    }

    @Override
    public void assertEventAccess(Object principal, long eventId) {
        access.assertCanManageTournament(requireOwner(principal), eventId);
    }

    @Override
    public Audience audience(Object principal, Long eventId) {
        return messages.audience(requireOwner(principal), eventId);
    }

    @Override
    public Preview preview(Object principal, Selection selection) {
        return messages.preview(requireOwner(principal), selection);
    }

    @Override
    public Translated translate(Object principal, Selection selection) {
        return translations.translate(requireOwner(principal), selection);
    }

    @Override
    public Prepared prepare(Object principal, Prepare request) {
        return campaigns.prepare(requireOwner(principal), request);
    }

    @Override
    public List<View> history(Object principal, Long eventId, int page) {
        return campaigns.history(requireOwner(principal), eventId, page);
    }

    @Override
    public View get(Object principal, UUID id) {
        return campaigns.get(requireOwner(principal), id);
    }

    @Override
    public View confirm(Object principal, UUID id) {
        return campaigns.confirm(requireOwner(principal), id);
    }

    @Override
    public View test(Object principal, UUID id, Action action) {
        return campaigns.test(requireOwner(principal), id, action);
    }

    @Override
    public View retry(Object principal, UUID id, Action action) {
        return campaigns.retry(requireOwner(principal), id, action);
    }

    private static Owner requireOwner(Object principal) {
        if (principal instanceof Owner owner) {
            return owner;
        }
        throw new AccessDeniedException("OWNER_REQUIRED");
    }
}
