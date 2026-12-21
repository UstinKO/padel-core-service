package com.padle.core.integrations.telegram;

import com.padle.core.application.telegram.TelegramCampaignStore;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.scheduling.annotation.Scheduled;

public class TelegramCampaignWorker {
    private static final Log log = LogFactory.getLog(TelegramCampaignWorker.class);
    private final BooleanSupplier enabled;
    private final TelegramCampaignStore store;
    private final Consumer<TelegramCampaignStore.Dispatch> dispatch;

    public TelegramCampaignWorker(BooleanSupplier enabled, TelegramCampaignStore store,
                                  Consumer<TelegramCampaignStore.Dispatch> dispatch) {
        this.enabled = enabled;
        this.store = store;
        this.dispatch = dispatch;
    }

    @Scheduled(fixedDelay = 1_000)
    public void tick() {
        if (!enabled.getAsBoolean()) {
            return;
        }
        store.recover();
        for (int index = 0; index < 10; index++) {
            var next = store.claim();
            if (next.isEmpty()) {
                return;
            }
            var item = next.orElseThrow();
            try {
                dispatch.accept(item);
            } catch (RuntimeException exception) {
                store.uncertain(item);
                log.warn("Рассылка %s: результат отправки не определён".formatted(item.campaignId()));
            }
        }
        store.finishCampaigns();
    }
}
