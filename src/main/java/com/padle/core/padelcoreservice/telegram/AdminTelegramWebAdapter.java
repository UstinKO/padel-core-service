package com.padle.core.padelcoreservice.telegram;

import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.telegram.TelegramModels.ConnectionStatistics;
import com.padle.core.padelcoreservice.telegram.TelegramModels.Summary;
import com.padle.core.padelcoreservice.telegram.TelegramConfirmationModels;
import com.padle.core.web.admin.AdminTelegramActions;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.service.TelegramParticipationCoordinator;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AdminTelegramWebAdapter implements AdminTelegramActions {
    private final PlayerTelegramLinks links;
    private final PlayerTelegramStore store;
    private final TelegramParticipationCoordinator participation;
    private final PlayerTelegramNotifications notifications;
    private final PlayerTelegramSummary summary;
    private final TelegramConfirmationComposer confirmationComposer;

    @Override
    public ConnectionStatistics connections() {
        return store.connectionStatistics();
    }

    @Override
    public Summary overview(long id, Owner owner) {
        return participation.summary(id, owner);
    }

    @Override
    public Summary request(long id, Owner owner) {
        if (!links.available()) {
            throw new AccountException(HttpStatus.CONFLICT, "TELEGRAM_UNAVAILABLE");
        }
        participation.request(id, owner).forEach(registration -> notifications.send(registration, false));
        return participation.summary(id, owner);
    }

    @Override
    public TelegramConfirmationModels.Preview preview(long id, Owner owner) {
        return confirmationComposer.preview(id, owner);
    }

    @Override
    public Summary send(long id, Owner owner, TelegramConfirmationModels.Send command) {
        return confirmationComposer.send(id, owner, command);
    }

    @Override
    public void summary(Owner owner) {
        summary.manual(owner);
    }
}
