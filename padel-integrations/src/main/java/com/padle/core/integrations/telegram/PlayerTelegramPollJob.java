package com.padle.core.integrations.telegram;

import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramApi.Update;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.application.telegram.PlayerTelegramPolling;
import java.util.List;
import java.util.UUID;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.web.client.RestClientException;

public class PlayerTelegramPollJob implements PlayerTelegramPolling {
    private static final int INCIDENT_THRESHOLD = 3;
    private static final Log log = LogFactory.getLog(PlayerTelegramPollJob.class);

    private final PlayerTelegramApi api;
    private final PlayerTelegramDeliveryStore store;
    private final UpdateHandler handler;
    private final Incidents incidents;
    private long consecutiveFailures;
    private boolean incidentOpen;

    public PlayerTelegramPollJob(PlayerTelegramApi api, PlayerTelegramDeliveryStore store,
                                 UpdateHandler handler, Incidents incidents) {
        this.api = api;
        this.store = store;
        this.handler = handler;
        this.incidents = incidents;
    }

    @Override
    public void poll() {
        if (!api.available()) {
            return;
        }
        UUID lease = UUID.randomUUID();
        if (!store.acquirePoll(lease)) {
            return;
        }
        try {
            for (var update : readUpdates(store.offset())) {
                if (!store.advance(lease, store.offset())) {
                    return;
                }
                handler.handle(update);
                if (!store.advance(lease, update.updateId() + 1)) {
                    return;
                }
            }
        } catch (RestClientException exception) {
            log.warn("Telegram: ошибка обработки полученного обновления (%s)"
                    .formatted(PollFailure.from(exception).getMessage()));
        } finally {
            store.release(lease);
        }
    }

    private List<Update> readUpdates(long offset) {
        List<Update> updates;
        try {
            updates = api.updates(offset);
        } catch (RestClientException exception) {
            recordFailure(PollFailure.from(exception));
            return List.of();
        }
        if (incidentOpen) {
            incidents.recover(consecutiveFailures);
        }
        consecutiveFailures = 0;
        incidentOpen = false;
        return updates;
    }

    private void recordFailure(PollFailure failure) {
        consecutiveFailures++;
        if (!incidentOpen && (failure.immediate() || consecutiveFailures >= INCIDENT_THRESHOLD)) {
            incidentOpen = true;
            incidents.open(failure.getMessage(), consecutiveFailures);
        } else {
            log.info("Telegram: сбой getUpdates (%s), неудачных попыток подряд %d"
                    .formatted(failure.getMessage(), consecutiveFailures));
        }
    }
}
