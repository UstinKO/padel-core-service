package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.CampaignTranslation;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.web.telegram.CampaignModels.Texts;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TelegramCampaignTranslator {
    private final CampaignTranslation provider;

    public Translation translate(String source) {
        try {
            var translated = provider.translate(source);
            return new Translation(translated.sourceLanguage(), translated.es(), translated.ru(), translated.en());
        } catch (CampaignTranslation.Failure failure) {
            var status = failure.error() == CampaignTranslation.Error.UNAVAILABLE
                    ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY;
            throw new AccountException(status, failure.getMessage());
        }
    }

    public record Translation(String sourceLanguage, String es, String ru, String en) {
        public Texts texts() { return new Texts(es, ru, en); }
    }
}
