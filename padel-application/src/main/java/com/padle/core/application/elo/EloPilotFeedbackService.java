package com.padle.core.application.elo;

import com.padle.core.application.elo.EloPilotFeedback.MailStatus;
import com.padle.core.application.elo.EloPilotFeedback.Source;
import com.padle.core.application.elo.EloPilotFeedback.Topic;
import com.padle.core.application.notification.EmailDelivery;
import java.lang.System.Logger.Level;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class EloPilotFeedbackService {
    private static final System.Logger LOG = System.getLogger(EloPilotFeedbackService.class.getName());
    private final EloPilotFeedback repository;
    private final EmailDelivery delivery;
    private final String recipient;
    private final String inboxUrl;

    public EloPilotFeedbackService(EloPilotFeedback repository, EmailDelivery delivery,
                                   String recipient,
                                   String baseUrl) {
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
            LOG.log(Level.WARNING, "Не отправлено уведомление об отзыве Elo №{0}: {1}", id,
                    exception.getCause().getClass().getSimpleName());
        }
        repository.markMail(id, status);
    }
}
