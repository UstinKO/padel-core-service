package com.padle.core.application.telegram;

import com.padle.core.application.telegram.CampaignModels.Texts;
import com.padle.core.application.telegram.TelegramCampaignStore.TextVersions;

final class CampaignTextSnapshots {
    private CampaignTextSnapshots() {}

    static Texts fromStored(TextVersions versions) {
        return new Texts(versions.es(), versions.ru(), versions.en());
    }

    static TextVersions toStored(Texts texts) {
        return new TextVersions(texts.es(), texts.ru(), texts.en());
    }
}
