package com.padle.core.persistence.league;

import com.padle.core.application.league.LeagueAnnouncements;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcLeagueAnnouncements implements LeagueAnnouncements {
    private final JdbcTemplate jdbc;

    public JdbcLeagueAnnouncements(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void enqueue(UUID dayId, long chatId, List<String> messages) {
        for (int index = 0; index < messages.size(); index++) {
            jdbc.update("""
                    INSERT INTO community_league_telegram (day_id, position, chat_id, message) VALUES (?, ?, ?, ?)
                    """, dayId, index + 1, chatId, messages.get(index));
        }
    }

    @Override
    public Optional<Dispatch> claim(long chatId) {
        return jdbc.query("""
                WITH next AS (
                    SELECT id FROM community_league_telegram WHERE chat_id = ? AND state = 'PENDING'
                    ORDER BY id FOR UPDATE SKIP LOCKED LIMIT 1
                )
                UPDATE community_league_telegram AS item SET state = 'SENDING', attempted_at = now()
                FROM next WHERE item.id = next.id RETURNING item.id, item.message
                """, (rs, row) -> new Dispatch(rs.getLong("id"), rs.getString("message")), chatId)
                .stream().findFirst();
    }

    @Override
    public void finish(long id, String state, Long messageId) {
        jdbc.update("UPDATE community_league_telegram SET state = ?, message_id = ? WHERE id = ? AND state = 'SENDING'",
                state, messageId, id);
    }
}
