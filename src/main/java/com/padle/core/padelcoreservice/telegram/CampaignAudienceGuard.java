package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.TelegramAudienceData;
import com.padle.core.application.telegram.TelegramCampaignStore;
import com.padle.core.application.telegram.TelegramManagementAccess;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.config.TelegramCampaignProperties;
import org.springframework.stereotype.Component;

@Component
class CampaignAudienceGuard extends com.padle.core.application.telegram.CampaignAudienceGuard {
    CampaignAudienceGuard(OwnerAccounts owners, TelegramAudienceData audience, TelegramManagementAccess access,
            PlayerTelegramAccess pilot, PlayerTelegramConnections connections, TelegramCampaignStore campaigns,
            PlayerTelegramProperties properties, TelegramCampaignProperties settings, PlayerTelegramApi api) {
        super(owners, audience, access, pilot, connections, campaigns, new Settings() {
            public boolean enabled() { return settings.enabled(); }
            public Long organizerChatId() { return properties.organizerChatId(); }
            public Long organizerOwnerId() { return properties.organizerOwnerId(); }
        }, api);
    }
}
