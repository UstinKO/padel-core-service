package com.padle.core.web.live;

import com.padle.core.web.live.PublicLiveDtos.Invalidation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

@Component
public class PublicLiveTopic {
    static final String PREFIX = "/topic/public/live/";
    private static final Logger log = LoggerFactory.getLogger(PublicLiveTopic.class);

    private final SimpMessagingTemplate messaging;

    public PublicLiveTopic(SimpMessagingTemplate messaging) {
        this.messaging = messaging;
    }

    public static String destination(long eventId) {
        return PREFIX + eventId;
    }

    public void publish(long eventId) {
        try {
            messaging.convertAndSend(destination(eventId), new Invalidation(eventId, "CHANGED"));
        } catch (MessagingException exception) {
            log.info("Публичное live-уведомление недоступно: eventId={}, type={}",
                    eventId, exception.getClass().getSimpleName());
        }
    }
}
