package com.padle.core.padelcoreservice.telegram;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.TelegramManagementAccess;
import com.padle.core.application.telegram.TelegramNotifications;
import com.padle.core.application.telegram.TelegramParticipationCoordinator;
import com.padle.core.application.telegram.TelegramParticipationData;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.telegram.TelegramConfirmationModels.Preview;
import com.padle.core.padelcoreservice.telegram.TelegramConfirmationModels.Send;
import com.padle.core.web.telegram.AdminTelegramWebAdapter;
import com.padle.core.web.telegram.TelegramCampaignWebMapper;
import io.micrometer.core.annotation.Timed;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class TelegramConfirmationComposer extends com.padle.core.application.telegram.TelegramConfirmationComposer
        implements AdminTelegramWebAdapter.Confirmations {
    private final TelegramCampaignWebMapper mapper;

    public TelegramConfirmationComposer(TelegramParticipationData data, TelegramManagementAccess rights,
            PlayerTelegramAccess access, PlayerTelegramApi api, TelegramParticipationCoordinator participation,
            TelegramNotifications notifications, PlatformTransactionManager transactions, TelegramCampaignWebMapper mapper) {
        super(data, rights, access, api, participation, notifications,
                change -> new TransactionTemplate(transactions).executeWithoutResult(status -> change.run()), new DraftCache());
        this.mapper = mapper;
    }

    private static final class DraftCache implements Drafts {
        private final Cache<UUID, Draft> cache = CacheBuilder.newBuilder().maximumSize(100)
                .expireAfterWrite(10, TimeUnit.MINUTES).build();

        public void put(UUID id, Draft draft) { cache.put(id, draft); }
        public Optional<Draft> find(UUID id) { return Optional.ofNullable(cache.getIfPresent(id)); }
        public void invalidate(UUID id) { cache.invalidate(id); }
    }

    @Timed("telegram.confirmation.preview")
    public Preview preview(long tournamentId, Owner owner) {
        return mapper.confirmation(preview(tournamentId, mapper.account(owner)));
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @Timed("telegram.confirmation.send")
    public TelegramModels.Summary send(long tournamentId, Owner owner, Send command) {
        return mapper.summary(send(tournamentId, mapper.account(owner), mapper.confirmation(command)));
    }
}
