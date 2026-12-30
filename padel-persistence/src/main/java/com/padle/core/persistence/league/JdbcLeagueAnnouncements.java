package com.padle.core.persistence.league;

import com.padle.core.application.league.LeagueAnnouncements;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcLeagueAnnouncements implements LeagueAnnouncements {
    private final JdbcTemplate jdbc;

    public JdbcLeagueAnnouncements(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void enqueue(UUID dayId, Destination destination, Integer league, String text, String richHtml, Photo photo) {
        jdbc.update("""
                INSERT INTO community_league_telegram
                  (day_id, position, chat_id, message, thread_id, league, rich_html, photo_jpeg, photo_caption)
                VALUES (?, 1, ?, ?, ?, ?, ?, ?, ?)
                """, dayId, destination.chatId(), text, destination.threadId(), league, richHtml,
                photo == null ? null : photo.jpeg(), photo == null ? null : photo.caption());
    }

    @Override
    public Optional<Dispatch> claim(Destination destination) {
        return jdbc.query("""
                WITH next AS (
                    SELECT id FROM community_league_telegram WHERE chat_id = ? AND state = 'PENDING'
                    AND thread_id IS NOT DISTINCT FROM CAST(? AS integer)
                    ORDER BY id FOR UPDATE SKIP LOCKED LIMIT 1
                )
                UPDATE community_league_telegram AS item SET state = 'SENDING', attempted_at = now()
                FROM next WHERE item.id = next.id
                RETURNING item.id, item.message, item.rich_html, item.league, item.photo_jpeg, item.photo_caption
                """, (rs, row) -> {
                    byte[] jpeg = rs.getBytes("photo_jpeg");
                    Photo photo = jpeg == null ? null : new Photo(jpeg, rs.getString("photo_caption"));
                    return new Dispatch(rs.getLong("id"), rs.getString("message"), rs.getString("rich_html"),
                            rs.getObject("league", Integer.class), photo);
                }, destination.chatId(), destination.threadId())
                .stream().findFirst();
    }

    @Override
    public void finish(long id, String state, Long messageId) {
        jdbc.update("UPDATE community_league_telegram SET state = ?, message_id = ? WHERE id = ? AND state = 'SENDING'",
                state, messageId, id);
    }
}
