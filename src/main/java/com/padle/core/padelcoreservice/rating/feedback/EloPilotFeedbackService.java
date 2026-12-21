package com.padle.core.padelcoreservice.rating.feedback;

import com.padle.core.application.elo.EloPilotFeedback;
import com.padle.core.application.elo.EloPilotFeedback.MailStatus;
import com.padle.core.application.elo.EloPilotFeedback.Source;
import com.padle.core.application.elo.EloPilotFeedback.Topic;
import com.padle.core.application.notification.EmailDelivery;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Slf4j
@Service
public class EloPilotFeedbackService {
    private final EloPilotFeedback repository;
    private final EmailDelivery delivery;
    private final String recipient;
    private final String inboxUrl;

    public EloPilotFeedbackService(EloPilotFeedback repository, EmailDelivery delivery,
                                   @Value("${app.rating.pilot.feedback-recipient:${app.admin-email}}") String recipient,
                                   @Value("${app.base-url}") String baseUrl) {
        this.repository = repository;
        this.delivery = delivery;
        this.recipient = recipient;
        this.inboxUrl = baseUrl.replaceFirst("/+$", "") + "/admin/rating-feedback";
    }

    public void submit(Long playerId, String author, UUID requestKey, Source source, Topic topic, String message) {
        // Вставка завершается до SMTP. Повтор того же запроса не создаёт отзыв или второе письмо.
        repository.insert(playerId, author, requestKey, source, topic, message)
                .ifPresent(this::notifyAdmin);
    }

    private void notifyAdmin(long id) {
        MailStatus status = MailStatus.SENT;
        try {
            delivery.sendText(recipient, "1-Padel — новый отзыв о рейтинге №" + id,
                    "Новый отзыв сохранён в админке 1-Padel.\n\n" + inboxUrl + "#" + id);
        } catch (EmailDelivery.Failure exception) {
            status = MailStatus.FAILED;
            log.warn("Не отправлено уведомление об отзыве Elo №{}: {}", id,
                    exception.getCause().getClass().getSimpleName());
        }
        repository.markMail(id, status);
    }
}
