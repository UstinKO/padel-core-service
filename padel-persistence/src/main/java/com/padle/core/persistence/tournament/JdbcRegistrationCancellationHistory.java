package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.CancellationHistory.Entry;
import com.padle.core.application.registration.RegistrationCancellationHistory;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class JdbcRegistrationCancellationHistory implements RegistrationCancellationHistory {
    private static final String SELECT = """
        SELECT e.id AS event_id, e.tournament_id AS tournament_id,
               m.registration_id, m.version, e.cancelled_at, e.actor_kind AS initiator,
               e.scope, e.reason_code, e.organizer_comment
          FROM registration_cancellations e JOIN registration_cancellation_members m ON m.event_id=e.id
        """;

    private final JdbcClient jdbc;

    @Override
    public void insert(Event event) {
        jdbc.sql("""
                INSERT INTO registration_cancellations
                  (id,tournament_id,cancelled_at,actor_kind,actor_id,scope,reason_code,channel,organizer_comment)
                VALUES (:id,:tournament,:at,:actor,:actorId,:scope,:reason,:channel,:comment)
                """)
                .param("id", event.id()).param("tournament", event.tournamentId())
                .param("at", event.cancelledAt()).param("actor", event.actor().name())
                .param("actorId", event.actorId()).param("scope", event.scope().name())
                .param("reason", event.reason().name()).param("channel", event.channel().name())
                .param("comment", event.organizerComment()).update();
    }

    @Override
    public void member(UUID eventId, Member member) {
        jdbc.sql("""
                INSERT INTO registration_cancellation_members
                  (event_id,registration_id,version,player_id,previous_status,registration_date,pair_booking_id,partner_id)
                VALUES (:event,:id,:version,:player,:status,:registered,:booking,:partner)
                """)
                .param("event", eventId).param("id", member.registrationId()).param("version", member.version())
                .param("player", member.playerId()).param("status", member.previousStatus().name())
                .param("registered", member.registrationDate()).param("booking", member.pairBookingId())
                .param("partner", member.partnerId()).update();
    }

    @Override
    public List<Entry> forPlayer(long playerId, Collection<Long> tournamentIds) {
        if (tournamentIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(SELECT + """
                WHERE (m.player_id=:player OR m.player_id IN (
                    SELECT guest_id FROM guest_profile_claims WHERE resolved_player_id=:player))
                  AND e.tournament_id IN (:events)
                ORDER BY e.recorded_at DESC,e.id DESC
                """).param("player", playerId).param("events", tournamentIds).query(Entry.class).list();
    }

    @Override
    public List<Entry> forManager(long tournamentId) {
        return jdbc.sql(SELECT + """
                WHERE e.tournament_id=:event ORDER BY e.recorded_at DESC,e.id DESC,m.registration_id
                """).param("event", tournamentId).query(Entry.class).list();
    }

    @Override
    public List<RosterEntry> rosterHistory(long tournamentId) {
        return jdbc.sql("""
                SELECT m.registration_id, m.player_id, m.partner_id, m.pair_booking_id AS booking_id,
                       e.cancelled_at AS at, e.actor_kind AS actor, e.actor_id, e.reason_code AS reason
                  FROM registration_cancellations e JOIN registration_cancellation_members m ON m.event_id=e.id
                 WHERE e.tournament_id=:event
                 UNION ALL
                SELECT r.id, r.player_id, r.partner_id, c.booking_id, c.cancelled_at,
                       'OWNER', c.cancelled_by, 'NO_SHOW'
                  FROM pair_cancellations_db c JOIN tournament_registrations_db r
                    ON r.tournament_id=c.tournament_id AND r.pair_booking_id=c.booking_id
                 WHERE c.tournament_id=:event AND c.no_show AND r.is_active
                 ORDER BY 5 DESC NULLS LAST, 1
                """).param("event", tournamentId).query(RosterEntry.class).list();
    }

    @Override
    public void recordTelegramWithdrawal(long registrationId, long cancelledVersion, long playerId) {
        int changed = jdbc.sql("""
                UPDATE registration_cancellations e SET channel='TELEGRAM'
                  FROM registration_cancellation_members m
                 WHERE m.event_id=e.id AND m.registration_id=:registration AND m.version=:version
                   AND m.player_id=:player AND e.actor_kind='PLAYER' AND e.actor_id=:player
                   AND e.scope='PARTICIPANT' AND e.reason_code='PARTICIPANT_WITHDRAWAL' AND e.channel='ACCOUNT'
                """).param("registration", registrationId).param("version", cancelledVersion)
                .param("player", playerId).update();
        if (changed != 1) {
            throw new IllegalStateException("Личная отмена из Telegram не найдена в истории");
        }
    }

    @Override
    public List<TelegramDecline> telegramDeclines(long tournamentId, boolean includeLegacyClinicReplies) {
        return jdbc.sql("""
                SELECT p.id AS player_id, concat_ws(' ', p.nombre, p.apellido) AS name,
                       e.recorded_at AT TIME ZONE current_setting('TimeZone') AS responded_at
                  FROM registration_cancellations e JOIN registration_cancellation_members m ON m.event_id=e.id
                  JOIN player_padel_db p ON p.id=m.player_id
                 WHERE e.tournament_id=:tournament AND e.channel='TELEGRAM'
                 UNION ALL
                SELECT p.id, concat_ws(' ', p.nombre, p.apellido), q.responded_at
                  FROM participation_requests_db q JOIN tournament_registrations_db r ON r.id=q.registration_id
                  JOIN player_padel_db p ON p.id=r.player_id
                 WHERE :includeLegacy AND r.tournament_id=:tournament AND q.trigger_kind='ORGANIZER'
                   AND q.participation_status='DECLINED' AND q.responded_at IS NOT NULL
                   AND NOT EXISTS (
                       SELECT 1 FROM registration_cancellation_members m
                       JOIN registration_cancellations e ON e.id=m.event_id
                       WHERE m.registration_id=r.id AND m.version=q.registration_version+1 AND e.channel='TELEGRAM'
                   )
                 ORDER BY responded_at DESC, player_id
                """).param("tournament", tournamentId).param("includeLegacy", includeLegacyClinicReplies)
                .query(TelegramDecline.class).list();
    }

    @Override
    public void saveReceipt(UUID eventId, ReceiptKey key, String body) {
        int changed = jdbc.sql("""
                UPDATE registration_cancellations SET receipt_actor=:actor,receipt_registration=:row,
                  receipt_version=:version,request_digest=:digest,receipt=CAST(:body AS jsonb)
                WHERE id=:event AND receipt IS NULL
                """).param("actor", key.actorId()).param("row", key.registrationId()).param("version", key.version())
                .param("digest", key.digest()).param("body", body).param("event", eventId).update();
        if (changed != 1) {
            throw new IllegalStateException("Результат отмены уже зафиксирован");
        }
    }

    @Override
    public Optional<String> receipt(ReceiptKey key) {
        return jdbc.sql("""
                SELECT receipt::text FROM registration_cancellations WHERE receipt_actor=:actor
                  AND receipt_registration=:row AND receipt_version=:version AND request_digest=:digest
                """).param("actor", key.actorId()).param("row", key.registrationId()).param("version", key.version())
                .param("digest", key.digest()).query(String.class).optional();
    }
}
