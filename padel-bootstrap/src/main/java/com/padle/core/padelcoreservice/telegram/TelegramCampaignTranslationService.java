package com.padle.core.padelcoreservice.telegram;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.padle.core.application.telegram.CampaignTranslation;
import com.padle.core.application.telegram.TelegramManagementAccess;
import com.padle.core.application.telegram.TelegramMessagePreviewService;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.telegram.CampaignModels.Translated;
import com.padle.core.web.telegram.TelegramAudienceModels.Selection;
import com.padle.core.web.telegram.TelegramCampaignWebMapper;
import com.padle.core.web.telegram.TelegramMessageWebAdapter;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.micrometer.core.annotation.Timed;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Service;

@Service
public class TelegramCampaignTranslationService extends com.padle.core.application.telegram.TelegramCampaignTranslationService
        implements TelegramMessageWebAdapter.Translations {
    private final TelegramCampaignWebMapper mapper;

    public TelegramCampaignTranslationService(CampaignAudienceGuard guard, TelegramMessagePreviewService preview,
            TelegramCampaignTranslator translator, TelegramManagementAccess access, TelegramCampaignWebMapper mapper) {
        super(guard, preview, source -> {
            var translated = translator.translate(source);
            return new CampaignTranslation.Translation(translated.sourceLanguage(), translated.es(), translated.ru(), translated.en());
        }, quota(), access);
        this.mapper = mapper;
    }

    private static Quota quota() {
        Cache<Long, Bucket> limits = CacheBuilder.newBuilder().maximumSize(10000).expireAfterAccess(1, TimeUnit.HOURS).build();
        return ownerId -> limits.asMap().computeIfAbsent(ownerId, key -> Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(6).refillGreedy(6, Duration.ofMinutes(1)).build())
                .addLimit(Bandwidth.builder().capacity(60).refillGreedy(60, Duration.ofHours(1)).build()).build()).tryConsume(1);
    }

    @Timed("telegram.campaign.translation")
    public Translated translate(Owner owner, Selection selection) {
        return mapper.translated(translate(mapper.account(owner), mapper.selection(selection)));
    }
}
