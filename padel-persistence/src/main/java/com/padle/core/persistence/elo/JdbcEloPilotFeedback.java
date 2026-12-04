package com.padle.core.persistence.elo;

import com.padle.core.application.elo.EloPilotFeedback;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class JdbcEloPilotFeedback implements EloPilotFeedback {
    private final JdbcClient jdbc;

    @Override
    public Optional<Long> insert(long playerId, String author, UUID requestKey, Source source,
                                 Topic topic, String message) {
        return jdbc.sql("""
                INSERT INTO elo_pilot_feedback_db (player_id, author_name, request_key, source, topic, message)
                VALUES (:playerId, :author, :requestKey, :source, :topic, :message)
                ON CONFLICT (player_id, request_key) DO NOTHING
                RETURNING id
                """)
                .param("playerId", playerId).param("author", author).param("requestKey", requestKey)
                .param("source", source.name()).param("topic", topic.name()).param("message", message)
                .query(Long.class).optional();
    }

    @Override
    public void markMail(long id, MailStatus status) {
        jdbc.sql("UPDATE elo_pilot_feedback_db SET mail_status = :status WHERE id = :id")
                .param("status", status.name()).param("id", id).update();
    }

    @Override
    public List<Entry> latest(Long before) {
        return jdbc.sql("""
                SELECT id, player_id, author_name, source, topic, message,
                       created_at AT TIME ZONE 'America/Argentina/Buenos_Aires' AS created_at, mail_status
                FROM elo_pilot_feedback_db
                WHERE id < :before
                ORDER BY id DESC
                LIMIT 50
                """)
                .param("before", before == null ? Long.MAX_VALUE : before)
                .query(Entry.class).list();
    }
}
