package com.padle.core.application.telegram;

import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.application.telegram.CampaignModels.LanguageCount;
import com.padle.core.application.telegram.CampaignModels.Texts;
import com.padle.core.application.telegram.CampaignModels.Translated;
import com.padle.core.application.telegram.TelegramAudienceModels.Candidate;
import com.padle.core.application.telegram.TelegramAudienceModels.Selection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class TelegramCampaignTranslationService {
    public interface Quota {
        boolean tryConsume(long ownerId);
    }

    private final CampaignAudienceGuard guard;
    private final TelegramMessagePreviewService preview;
    private final CampaignTranslation translator;
    private final Quota quota;
    private final TelegramManagementAccess access;

    public Translated translate(OwnerAccount session, Selection selection) {
        var actor = guard.actor(session.id());
        var audience = preview.preview(actor, selection);
        if (audience.recipients().isEmpty()) {
            return new Translated("other", Texts.empty(), List.of());
        }
        if (!quota.tryConsume(actor.id())) {
            throw access.rejected(TelegramManagementAccess.Failure.LIMIT, "TELEGRAM_TRANSLATION_LIMIT");
        }
        var translation = translator.translate(selection.text());
        var counts = audience.recipients().stream().collect(Collectors.groupingBy(
                Candidate::language, Collectors.counting()));
        var languages = counts.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> new LanguageCount(entry.getKey(), entry.getValue())).toList();
        return new Translated(translation.sourceLanguage(), new Texts(translation.es(), translation.ru(), translation.en()), languages);
    }
}
