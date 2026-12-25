package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.TelegramAudienceData;
import com.padle.core.application.telegram.TelegramManagementAccess;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.mapper.TelegramAudienceMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.telegram.TelegramAudienceModels.*;
import com.padle.core.web.telegram.TelegramCampaignWebMapper;
import com.padle.core.web.telegram.TelegramMessageWebAdapter;
import io.micrometer.core.annotation.Timed;
import org.springframework.stereotype.Service;

@Service
public class TelegramMessagePreviewService extends com.padle.core.application.telegram.TelegramMessagePreviewService
        implements TelegramMessageWebAdapter.Messages {
    private final TelegramCampaignWebMapper mapper;

    public TelegramMessagePreviewService(TelegramAudienceData data, TelegramAudienceMapper people,
            PlayerTelegramProperties settings, TelegramManagementAccess access, ParticipationRequestStore requests,
            PlayerTelegramConnections connections, PlayerTelegramAccess pilot, TelegramCampaignWebMapper mapper) {
        super(data, people, settings, access, requests, connections, pilot);
        this.mapper = mapper;
    }

    @Timed("telegram.message.audience")
    public Audience audience(Owner owner, Long tournamentId) {
        return mapper.audience(audience(mapper.account(owner), tournamentId));
    }

    @Timed("telegram.message.preview")
    public Preview preview(Owner owner, Selection selection) {
        return mapper.preview(preview(mapper.account(owner), mapper.selection(selection)));
    }
}
