package com.padle.core.web.telegram;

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

public interface TelegramMessageAdministration {
    void assertGlobalAccess(Object principal);

    void assertEventAccess(Object principal, long eventId);

    Audience audience(Object principal, Long eventId);

    Preview preview(Object principal, Selection selection);

    Translated translate(Object principal, Selection selection);

    Prepared prepare(Object principal, Prepare request);

    List<View> history(Object principal, Long eventId, int page);

    View get(Object principal, UUID id);

    View confirm(Object principal, UUID id);

    View test(Object principal, UUID id, Action action);

    View retry(Object principal, UUID id, Action action);
}
