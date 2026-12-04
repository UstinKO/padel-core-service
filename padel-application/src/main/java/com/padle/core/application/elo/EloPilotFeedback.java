package com.padle.core.application.elo;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EloPilotFeedback {
    enum Source { DASHBOARD, RANKING }
    enum Topic { QUESTION, IDEA, ERROR, OTHER }
    enum MailStatus { PENDING, SENT, FAILED }

    record Entry(long id, long playerId, String authorName, Source source, Topic topic,
                 String message, LocalDateTime createdAt, MailStatus mailStatus) { }

    Optional<Long> insert(long playerId, String author, UUID requestKey, Source source, Topic topic, String message);

    void markMail(long id, MailStatus status);

    List<Entry> latest(Long before);
}
