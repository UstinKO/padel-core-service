package com.padle.core.integrations.marketing;

import com.padle.core.application.registration.MarketingEvents;
import com.padle.core.application.registration.MarketingEvents.Delivery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

public class MetaDeliveryJob {
    private static final Logger log = LoggerFactory.getLogger(MetaDeliveryJob.class);

    private final MetaProperties properties;
    private final MarketingEvents events;
    private final MetaCapiClient client;

    MetaDeliveryJob(MetaProperties properties, MarketingEvents events, MetaCapiClient client) {
        this.properties = properties;
        this.events = events;
        this.client = client;
    }

    @Scheduled(fixedDelayString = "${app.analytics.meta.delivery-delay-ms:10000}")
    public void deliver() {
        if (!properties.serverEnabled()) {
            return;
        }
        try {
            for (int index = 0; index < 20; index++) {
                var next = events.claim(properties.testMode());
                if (next.isEmpty()) {
                    return;
                }
                deliver(next.orElseThrow());
            }
        } catch (RuntimeException exception) {
            // HTTP-исключения могут содержать секрет и данные сопоставления.
            log.error("Доставка Meta прервана; аренда события истечёт для повторной попытки ({})", exception.getClass().getSimpleName());
        }
    }

    private void deliver(Delivery event) {
        MetaCapiClient.Result result = client.send(event);
        events.finish(event, result.accepted(), result.httpStatus());
        if (result.messageCount() > 0) {
            log.warn("Meta вернула сообщения для события {} (HTTP {}, сообщений: {}); проверьте настройки и Test Events",
                    event.eventId(), result.httpStatus(), result.messageCount());
        }
        if (!result.accepted()) {
            log.warn("Meta не приняла событие {}, HTTP {}", event.eventId(), result.httpStatus());
        }
    }
}
