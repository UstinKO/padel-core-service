package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.TelegramCampaignStore.TextVersions;
import com.padle.core.web.telegram.CampaignModels.Texts;

final class CampaignTextSnapshots {
    private CampaignTextSnapshots() {}

    static Texts fromStored(TextVersions versions) {
        return new Texts(versions.es(), versions.ru(), versions.en());
    }

    static TextVersions toStored(Texts texts) {
        return new TextVersions(texts.es(), texts.ru(), texts.en());
    }
}
