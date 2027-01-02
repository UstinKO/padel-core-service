package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.RegistrationCancellationHistory;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.application.telegram.TelegramManagementAccess;
import com.padle.core.application.telegram.TelegramParticipationData;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.telegram.TelegramModels.Summary;
import com.padle.core.web.telegram.AdminTelegramWebAdapter;
import com.padle.core.web.telegram.TelegramCampaignWebMapper;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TelegramParticipationCoordinator extends com.padle.core.application.telegram.TelegramParticipationCoordinator
        implements AdminTelegramWebAdapter.Participation {
    private final TelegramCampaignWebMapper mapper;

    public TelegramParticipationCoordinator(TelegramParticipationData data, ParticipationRequestStore requests,
            TelegramManagementAccess access, PlayerTelegramConnections connections, PlayerTelegramDeliveryStore deliveries,
            PlayerTelegramAccess pilot, TelegramCampaignWebMapper mapper, RegistrationCancellationHistory cancellationHistory) {
        super(data, requests, access, connections, deliveries, pilot, cancellationHistory);
        this.mapper = mapper;
    }

    @Transactional
    public List<Long> request(long tournamentId, Owner owner) {
        return request(tournamentId, mapper.account(owner));
    }

    public Summary summary(long tournamentId, Owner owner) {
        return mapper.summary(summary(tournamentId, mapper.account(owner)));
    }
}
