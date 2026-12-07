package com.padle.core.persistence.telegram;

import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramConnections.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Collections;
import java.util.Optional;
import java.util.function.LongPredicate;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class JdbcPlayerTelegramConnections implements PlayerTelegramConnections {
    private final JdbcTemplate jdbc;

    public boolean invitationDismissed(long playerId) {
        return jdbc.query("SELECT telegram_invitation_dismissed FROM player_contact_preferences WHERE player_id=?",
                (row, index) -> row.getBoolean(1), playerId).stream().findFirst().orElse(false);
    }

    @Transactional
    public void invitationDismissed(long playerId, boolean dismissed) {
        lockConnections();
        jdbc.update("""
                INSERT INTO player_contact_preferences(player_id, preference, telegram_invitation_dismissed)
                VALUES (?, 'UNSPECIFIED', ?)
                ON CONFLICT (player_id) DO UPDATE
                SET telegram_invitation_dismissed=EXCLUDED.telegram_invitation_dismissed
                """, playerId, dismissed);
    }

    @Transactional(readOnly = true)
    public Statistics connectionStatistics() {
        return jdbc.queryForObject("""
                WITH statuses AS (
                  SELECT CASE
                    WHEN lower(p.email) LIKE '%@1padel.guest' THEN 'GUEST'
                    WHEN pref.preference='WHATSAPP' THEN 'WHATSAPP'
                    WHEN c.enabled AND c.user_id>0 AND c.chat_id=c.user_id THEN 'CONNECTED'
                    WHEN pref.telegram_invitation_dismissed THEN 'DECLINED'
                    ELSE 'NOT_CONNECTED' END AS status
                  FROM player_padel_db p
                  LEFT JOIN player_contact_preferences pref ON pref.player_id=p.id
                  LEFT JOIN player_telegram_connections c ON c.player_id=p.id
                  WHERE p.activo=true
                )
                SELECT count(*) FILTER (WHERE status<>'GUEST'),
                  count(*) FILTER (WHERE status='CONNECTED'), count(*) FILTER (WHERE status='NOT_CONNECTED'),
                  count(*) FILTER (WHERE status='WHATSAPP'), count(*) FILTER (WHERE status='DECLINED'),
                  count(*) FILTER (WHERE status='GUEST') FROM statuses
                """, (row, index) -> new Statistics(row.getLong(1), row.getLong(2), row.getLong(3),
                row.getLong(4), row.getLong(5), row.getLong(6)));
    }

    public Preference preference(long playerId) {
        return jdbc.query("SELECT preference FROM player_contact_preferences WHERE player_id = ?",
                (r, n) -> Preference.valueOf(r.getString("preference")), playerId)
                .stream().findFirst().orElse(Preference.UNSPECIFIED);
    }

    public Map<Long, Preference> preferences(List<Long> playerIds) {
        if (playerIds.isEmpty()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(playerIds.size(), "?"));
        return jdbc.query("SELECT player_id, preference FROM player_contact_preferences WHERE player_id IN ("
                        + placeholders + ")", (r, n) -> Map.entry(r.getLong("player_id"),
                        Preference.valueOf(r.getString("preference"))), playerIds.toArray())
                .stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    @Transactional
    public void preference(long playerId, Preference preference) {
        lockConnections();
        savePreference(playerId, preference);
        if (preference == Preference.WHATSAPP) {
            removeConnection(playerId);
        }
    }

    private void savePreference(long playerId, Preference preference) {
        jdbc.update("""
                INSERT INTO player_contact_preferences(player_id, preference) VALUES (?, ?)
                ON CONFLICT (player_id) DO UPDATE SET preference = EXCLUDED.preference
                """, playerId, preference.name());
    }

    private void lockConnections() {
        jdbc.execute("SELECT pg_advisory_xact_lock(1294001)");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void guardConnections() { lockConnections(); }

    public Optional<Connection> connection(long playerId) {
        return jdbc.query("SELECT * FROM player_telegram_connections WHERE player_id = ?",
                (r, n) -> new Connection(r.getLong("player_id"), r.getLong("user_id"),
                        r.getLong("chat_id"), r.getBoolean("enabled")), playerId).stream().findFirst();
    }

    public Map<Long, Connection> connections(List<Long> playerIds) {
        if (playerIds.isEmpty()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(playerIds.size(), "?"));
        return jdbc.query("SELECT * FROM player_telegram_connections WHERE player_id IN (" + placeholders + ")",
                (r, n) -> new Connection(r.getLong("player_id"), r.getLong("user_id"),
                        r.getLong("chat_id"), r.getBoolean("enabled")), playerIds.toArray())
                .stream().collect(Collectors.toMap(Connection::playerId, connection -> connection));
    }

    public Optional<Generation> generation(long userId) {
        return jdbc.query("SELECT player_id,user_id,linked_at FROM player_telegram_connections WHERE user_id=? AND enabled",
                (row, index) -> new Generation(row.getLong("player_id"), row.getLong("user_id"),
                        row.getObject("linked_at", OffsetDateTime.class)), userId).stream().findFirst();
    }

    public Optional<Connection> byUser(long userId) {
        return jdbc.query("SELECT * FROM player_telegram_connections WHERE user_id = ? AND enabled",
                (r, n) -> new Connection(r.getLong("player_id"), r.getLong("user_id"),
                        r.getLong("chat_id"), true), userId).stream().findFirst();
    }

    @Transactional
    public void token(long playerId, String hash, OffsetDateTime expiresAt, String locale) {
        lockConnections();
        savePreference(playerId, Preference.TELEGRAM);
        jdbc.update("UPDATE player_padel_db SET preferred_locale = ? WHERE id = ?", locale, playerId);
        jdbc.update("""
                INSERT INTO player_telegram_tokens(player_id, token_hash, expires_at) VALUES (?, ?, ?)
                ON CONFLICT (player_id) DO UPDATE SET token_hash = EXCLUDED.token_hash,
                    expires_at = EXCLUDED.expires_at
                """, playerId, hash, expiresAt);
    }

    @Transactional
    public Optional<Long> bind(String hash, long userId, long chatId, LongPredicate allowed) {
        lockConnections();
        var player = jdbc.queryForList("""
                SELECT t.player_id FROM player_telegram_tokens t JOIN player_padel_db p ON p.id = t.player_id
                WHERE t.token_hash = ? AND t.expires_at > CURRENT_TIMESTAMP AND p.activo = true
                FOR UPDATE OF t
                """, Long.class, hash).stream().findFirst();
        return player.filter(allowed::test).filter(id -> jdbc.queryForObject("""
                SELECT COUNT(*) FROM player_telegram_connections WHERE user_id = ? AND player_id <> ?
                """, Long.class, userId, id) == 0).map(id -> {
            saveConnection(id, userId, chatId);
            jdbc.update("DELETE FROM player_telegram_onboarding WHERE player_id=? OR user_id=?", id, userId);
            jdbc.update("DELETE FROM player_telegram_tokens WHERE player_id = ?", id);
            savePreference(id, Preference.TELEGRAM);
            return id;
        });
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void saveConnection(long playerId, long userId, long chatId) {
        lockConnections();
        jdbc.update("""
                INSERT INTO player_telegram_connections(player_id,user_id,chat_id,enabled)
                VALUES (?,?,?,true) ON CONFLICT (player_id) DO UPDATE
                SET user_id=EXCLUDED.user_id,chat_id=EXCLUDED.chat_id,enabled=true,linked_at=CURRENT_TIMESTAMP
                """, playerId,userId,chatId);
        savePreference(playerId, Preference.TELEGRAM);
    }

    @Transactional
    public void disconnect(long playerId) {
        lockConnections();
        removeConnection(playerId);
    }

    private void removeConnection(long playerId) {
        jdbc.update("""
                DELETE FROM player_telegram_onboarding WHERE player_id=? OR user_id IN
                (SELECT user_id FROM player_telegram_connections WHERE player_id=?)
                """, playerId, playerId);
        jdbc.update("DELETE FROM player_telegram_connections WHERE player_id = ?", playerId);
        jdbc.update("DELETE FROM player_telegram_tokens WHERE player_id = ?", playerId);
    }

}
