package com.padle.core.persistence.registration;

import com.padle.core.application.registration.PairReplacementNotices;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcPairReplacementNotices implements PairReplacementNotices {
    private final JdbcClient jdbc;

    @Override
    public Notice record(NewNotice notice) {
        return jdbc.sql("""
                INSERT INTO pair_replacement_notices_db
                    (player_id, tournament_id, tournament_name, booker_name, replacement_name)
                VALUES (:playerId, :tournamentId, :tournamentName, :bookerName, :replacementName)
                RETURNING id, tournament_name, booker_name, replacement_name
                """).paramSource(notice).query(Notice.class).single();
    }

    @Override
    public List<Notice> unread(long playerId) {
        return jdbc.sql("""
                SELECT id, tournament_name, booker_name, replacement_name
                FROM pair_replacement_notices_db
                WHERE player_id = :playerId AND dismissed_at IS NULL
                ORDER BY id DESC LIMIT 20
                """).param("playerId", playerId).query(Notice.class).list();
    }

    @Override
    public void dismiss(long playerId, long noticeId) {
        jdbc.sql("""
                UPDATE pair_replacement_notices_db SET dismissed_at = CURRENT_TIMESTAMP
                WHERE id = :noticeId AND player_id = :playerId AND dismissed_at IS NULL
                """).param("noticeId", noticeId).param("playerId", playerId).update();
    }
}
