package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.TelegramAudienceData;
import com.padle.core.application.telegram.TelegramCampaignStore;
import com.padle.core.application.telegram.TelegramManagementAccess;
import com.padle.core.application.telegram.TelegramMessagePreviewService;
import com.padle.core.padelcoreservice.mapper.TelegramAudienceMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.telegram.CampaignModels.*;
import com.padle.core.web.telegram.TelegramCampaignWebMapper;
import com.padle.core.web.telegram.TelegramMessageWebAdapter;
import io.micrometer.core.annotation.Timed;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TelegramCampaignService extends com.padle.core.application.telegram.TelegramCampaignService
        implements TelegramMessageWebAdapter.Campaigns {
    private final TelegramCampaignWebMapper mapper;

    public TelegramCampaignService(TelegramCampaignStore store, TelegramMessagePreviewService preview,
            CampaignAudienceGuard guard, PlayerTelegramConnections connections, TelegramAudienceData audience,
            TelegramAudienceMapper people, TelegramManagementAccess access, TelegramCampaignWebMapper mapper) {
        super(store, preview, guard, connections, audience, people, access);
        this.mapper = mapper;
    }

    @Transactional
    public Prepared prepare(Owner owner, Prepare request) {
        return mapper.prepared(prepare(mapper.account(owner), mapper.prepare(request)));
    }

    @Transactional
    public View confirm(Owner owner, UUID id) {
        return mapper.view(confirm(mapper.account(owner), id));
    }

    @Transactional
    public View test(Owner owner, UUID id, Action action) {
        return mapper.view(test(mapper.account(owner), id, mapper.action(action)));
    }

    @Transactional
    public View retry(Owner owner, UUID id, Action action) {
        return mapper.view(retry(mapper.account(owner), id, mapper.action(action)));
    }

    public View get(Owner owner, UUID id) {
        return mapper.view(get(mapper.account(owner), id));
    }

    @Timed("telegram.campaign.history")
    public List<View> history(Owner owner, Long event, int page) {
        return history(mapper.account(owner), event, page).stream().map(mapper::view).toList();
    }
}
