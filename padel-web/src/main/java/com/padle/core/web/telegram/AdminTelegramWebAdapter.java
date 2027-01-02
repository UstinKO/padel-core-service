package com.padle.core.web.telegram;

import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramScheduler;
import com.padle.core.application.telegram.TelegramNotifications;
import com.padle.core.application.telegram.TelegramOrganizerSummary;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.telegram.TelegramConfirmationModels;
import com.padle.core.padelcoreservice.telegram.TelegramModels.ConnectionStatistics;
import com.padle.core.padelcoreservice.telegram.TelegramModels.Summary;
import com.padle.core.web.admin.AdminTelegramActions;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AdminTelegramWebAdapter implements AdminTelegramActions {
    public interface Participation {
        List<Long> request(long tournamentId, Owner owner);
        Summary summary(long tournamentId, Owner owner);
    }

    public interface Confirmations {
        TelegramConfirmationModels.Preview preview(long tournamentId, Owner owner);
        Summary send(long tournamentId, Owner owner, TelegramConfirmationModels.Send command);
    }

    private final PlayerTelegramScheduler.Availability links;
    private final PlayerTelegramConnections store;
    private final Participation participation;
    private final TelegramNotifications notifications;
    private final TelegramOrganizerSummary summary;
    private final Confirmations confirmationComposer;

    @Override
    public ConnectionStatistics connections() {
        var result = store.connectionStatistics();
        return new ConnectionStatistics(result.registered(), result.connected(), result.notConnected(),
                result.whatsapp(), result.declined(), result.guests());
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
        try {
            summary.manual(owner.getId());
        } catch (TelegramOrganizerSummary.Unavailable failure) {
            throw new AccountException(HttpStatus.CONFLICT, "TELEGRAM_UNAVAILABLE");
        } catch (TelegramOrganizerSummary.Forbidden failure) {
            throw new AccessDeniedException("Сводка Telegram не настроена для этого организатора");
        }
    }
}
