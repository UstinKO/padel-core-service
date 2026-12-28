package com.padle.core.persistence.league;

import com.padle.core.application.league.LeagueAnnouncements.Destination;
import com.padle.core.application.league.LeagueOperationsStore;
import com.padle.core.application.league.LeagueStore.Player;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcLeagueOperationsStore implements LeagueOperationsStore {
    private static final String BOOKING = "SELECT * FROM community_league_booking";
    private static final String POLL = """
            SELECT b.*, p.id AS poll_id, p.closes AS poll_closes, p.plays AS poll_plays,
                   p.version AS poll_version, p.finished, p.selected, p.reserve, p.note
            FROM community_league_poll p JOIN community_league_booking b ON b.id=p.booking_id
            """;
    private final JdbcTemplate jdbc;

    public JdbcLeagueOperationsStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Booking> bookings(int league) {
        return jdbc.query(BOOKING + " WHERE league=? ORDER BY opens DESC, id LIMIT 100",
                (rs, row) -> booking(rs), league);
    }

    @Override
    public Optional<Booking> booking(UUID id, boolean lock) {
        return jdbc.query(BOOKING + " WHERE id=?" + (lock ? " FOR UPDATE" : ""),
                (rs, row) -> booking(rs), id).stream().findFirst();
    }

    @Override
    public Optional<Booking> dueBooking(Instant now) {
        return jdbc.query(BOOKING + " WHERE state='ACTIVE' AND opens<=? ORDER BY opens,id LIMIT 1 FOR UPDATE SKIP LOCKED",
                (rs, row) -> booking(rs), utc(now)).stream().findFirst();
    }

    @Override
    public void insertBooking(Booking b) {
        jdbc.update("""
                INSERT INTO community_league_booking
                    (id,league,club,court,description,opens,closes,plays,weekly,state)
                VALUES (?,?,?,?,?,?,?,?,?,?)
                """, b.id(), b.league(), b.club(), b.court(), b.description(),
                utc(b.opens()), utc(b.closes()), utc(b.plays()), b.weekly(), b.state().name());
    }

    @Override
    public void updateBooking(Booking b) {
        jdbc.update("""
                UPDATE community_league_booking SET league=?,club=?,court=?,description=?,opens=?,closes=?,plays=?,
                    weekly=?,state=?,version=? WHERE id=?
                """, b.league(), b.club(), b.court(), b.description(), utc(b.opens()), utc(b.closes()), utc(b.plays()),
                b.weekly(), b.state().name(), b.version(), b.id());
    }

    @Override
    public List<Poll> polls(int league) {
        return jdbc.query(POLL + " WHERE b.league=? ORDER BY p.plays DESC,p.id LIMIT 60",
                (rs, row) -> poll(rs), league);
    }

    @Override
    public Optional<Poll> poll(UUID id, boolean lock) {
        return jdbc.query(POLL + " WHERE p.id=?" + (lock ? " FOR UPDATE OF p" : ""),
                (rs, row) -> poll(rs), id).stream().findFirst();
    }

    @Override
    public Optional<Poll> duePoll(Instant now) {
        return jdbc.query(POLL + " WHERE NOT p.finished AND p.closes<=? ORDER BY p.closes,p.id LIMIT 1 FOR UPDATE OF p SKIP LOCKED",
                (rs, row) -> poll(rs), utc(now)).stream().findFirst();
    }

    @Override
    public void insertPoll(Poll poll) {
        jdbc.update("INSERT INTO community_league_poll (id,booking_id,closes,plays) VALUES (?,?,?,?)",
                poll.id(), poll.booking().id(), utc(poll.closes()), utc(poll.plays()));
    }

    @Override
    public void finishPoll(Poll p) {
        jdbc.update("""
                UPDATE community_league_poll SET finished=true, selected=ARRAY(SELECT unnest(string_to_array(?,','))),
                    reserve=ARRAY(SELECT unnest(string_to_array(?,','))), note=?, version=? WHERE id=?
                """, String.join(",", p.selected()), String.join(",", p.reserve()), p.note(), p.version(), p.id());
    }

    @Override
    public Optional<String> voter(int league, long telegramId) {
        return jdbc.queryForList("""
                SELECT lp.ref FROM community_league_player lp
                JOIN player_padel_db p ON p.id=lp.account_id
                JOIN player_telegram_connections c ON c.player_id=p.id
                WHERE lp.league=? AND NOT lp.archived AND p.activo AND p.email_confirmado AND c.enabled AND c.user_id=?
                """, String.class, league, telegramId).stream().findFirst();
    }

    @Override
    public void vote(UUID poll, String ref, long telegramId, boolean join, Instant now, long updateId) {
        jdbc.update("""
                INSERT INTO community_league_vote (poll_id,player_ref,telegram_id,active,joined,joined_event,event_id)
                VALUES (?,?,?,?,?,?,?)
                ON CONFLICT (poll_id,player_ref) DO UPDATE SET telegram_id=EXCLUDED.telegram_id,
                    active=EXCLUDED.active,
                    joined=CASE WHEN community_league_vote.active AND EXCLUDED.active
                                    AND community_league_vote.telegram_id=EXCLUDED.telegram_id
                                THEN community_league_vote.joined ELSE EXCLUDED.joined END,
                    joined_event=CASE WHEN community_league_vote.active AND EXCLUDED.active
                                          AND community_league_vote.telegram_id=EXCLUDED.telegram_id
                                      THEN community_league_vote.joined_event ELSE EXCLUDED.joined_event END,
                    event_id=EXCLUDED.event_id
                WHERE community_league_vote.event_id<EXCLUDED.event_id
                """, poll, ref, telegramId, join, utc(now), updateId, updateId);
    }

    @Override
    public List<String> votes(UUID poll, int league) {
        return jdbc.queryForList("""
                SELECT v.player_ref FROM community_league_vote v
                JOIN community_league_player lp ON lp.ref=v.player_ref
                JOIN player_padel_db p ON p.id=lp.account_id
                JOIN player_telegram_connections c ON c.player_id=p.id AND c.user_id=v.telegram_id
                WHERE v.poll_id=? AND v.active AND lp.league=? AND NOT lp.archived
                    AND p.activo AND p.email_confirmado AND c.enabled
                ORDER BY v.joined,v.joined_event,v.player_ref
                """, String.class, poll, league);
    }

    @Override
    public List<Player> rosterAt(Instant before) {
        return jdbc.query("""
                SELECT p.ref,p.label,p.baseline,p.account_id,
                    CASE WHEN c.id IS NULL THEN p.league ELSE c.league_before END AS effective_league,
                    CASE WHEN c.id IS NULL THEN p.archived ELSE c.archived_before END AS effective_archived
                FROM community_league_player p LEFT JOIN LATERAL (
                    SELECT id,league_before,archived_before FROM community_league_roster_change
                    WHERE player_ref=p.ref AND recorded_at>=? ORDER BY recorded_at,id LIMIT 1
                ) c ON true
                ORDER BY p.ref
                """, (rs, row) -> new Player(rs.getString("ref"), rs.getString("label"),
                rs.getObject("effective_league", Integer.class), rs.getInt("baseline"),
                rs.getBoolean("effective_archived"), rs.getObject("account_id", Long.class)), utc(before));
    }

    @Override
    public boolean messageExists(String key) {
        return message(key).isPresent();
    }

    @Override
    public Optional<Message> message(String key) {
        return jdbc.query("SELECT * FROM community_league_operation_message WHERE id=?",
                (rs, row) -> message(rs), key).stream().findFirst();
    }

    @Override
    public void enqueue(String key, Destination to, String text, String html, UUID action) {
        jdbc.update("""
                INSERT INTO community_league_operation_message (id,chat_id,thread_id,text,html,poll_action)
                VALUES (?,?,?,?,?,?)
                ON CONFLICT (id) DO UPDATE SET text=EXCLUDED.text,html=EXCLUDED.html,poll_action=EXCLUDED.poll_action,
                    version=community_league_operation_message.version+1,
                    status=CASE WHEN community_league_operation_message.status='SENDING'
                        OR (community_league_operation_message.status='UNKNOWN'
                            AND community_league_operation_message.message_id IS NULL)
                        THEN community_league_operation_message.status ELSE 'PENDING' END
                WHERE (community_league_operation_message.text, community_league_operation_message.html,
                       community_league_operation_message.poll_action)
                      IS DISTINCT FROM (EXCLUDED.text,EXCLUDED.html,EXCLUDED.poll_action)
                """, key,to.chatId(),to.threadId(),text,html,action);
    }

    @Override
    public void recoverMessages(Instant before) {
        jdbc.update("""
                UPDATE community_league_operation_message
                SET status=CASE WHEN message_id IS NULL THEN 'UNKNOWN' ELSE 'PENDING' END
                WHERE status='SENDING' AND attempted<?
                """, utc(before));
    }

    @Override
    public Optional<Message> claim() {
        return jdbc.query("""
                WITH next AS (
                    SELECT id FROM community_league_operation_message WHERE status='PENDING'
                    ORDER BY CASE WHEN id LIKE 'poll:%' AND poll_action IS NULL THEN 0 ELSE 1 END,
                             attempted NULLS FIRST,id LIMIT 1 FOR UPDATE SKIP LOCKED
                )
                UPDATE community_league_operation_message m SET status='SENDING',attempted=now()
                FROM next WHERE m.id=next.id RETURNING m.*
                """, (rs, row) -> message(rs)).stream().findFirst();
    }

    @Override
    public void finishMessage(String key, int version, String status, Long telegramMessage) {
        jdbc.update("""
                UPDATE community_league_operation_message SET message_id=coalesce(CAST(? AS BIGINT),message_id),
                    status=CASE WHEN version<>?
                       AND (CAST(? AS BIGINT) IS NOT NULL OR message_id IS NOT NULL OR ?<>'UNKNOWN')
                       THEN 'PENDING' ELSE ? END
                WHERE id=? AND status='SENDING'
                """, telegramMessage, version, telegramMessage, status, status, key);
    }

    private static Booking booking(ResultSet rs) throws SQLException {
        return new Booking(rs.getObject("id", UUID.class), rs.getInt("league"), rs.getString("club"),
                rs.getString("court"), rs.getString("description"), instant(rs,"opens"), instant(rs,"closes"),
                instant(rs,"plays"), rs.getBoolean("weekly"), BookingState.valueOf(rs.getString("state")),
                rs.getInt("version"));
    }

    private static Poll poll(ResultSet rs) throws SQLException {
        return new Poll(rs.getObject("poll_id", UUID.class), booking(rs), instant(rs,"poll_closes"),
                instant(rs,"poll_plays"), rs.getBoolean("finished"), refs(rs,"selected"), refs(rs,"reserve"),
                rs.getString("note"), rs.getInt("poll_version"));
    }

    private static List<String> refs(ResultSet rs, String key) throws SQLException {
        var array = rs.getArray(key);
        try {
            return List.of((String[]) array.getArray());
        } finally {
            array.free();
        }
    }

    private static Message message(ResultSet rs) throws SQLException {
        return new Message(rs.getString("id"), new Destination(rs.getLong("chat_id"), rs.getObject("thread_id", Integer.class)),
                rs.getString("text"), rs.getString("html"), rs.getObject("poll_action", UUID.class),
                rs.getObject("message_id", Long.class), rs.getInt("version"), rs.getString("status"));
    }

    private static Instant instant(ResultSet rs, String key) throws SQLException {
        return rs.getObject(key, OffsetDateTime.class).toInstant();
    }

    private static OffsetDateTime utc(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }
}
