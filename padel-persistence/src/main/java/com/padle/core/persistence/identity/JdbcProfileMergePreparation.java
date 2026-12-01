package com.padle.core.persistence.identity;

import com.padle.core.application.identity.GuestProfileHistory;
import com.padle.core.application.identity.ProfileMergePreparation;
import com.padle.core.application.ranking.ClassicMatchScore;
import com.padle.core.application.ranking.RankingStatistics;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

@Repository
@RequiredArgsConstructor
public class JdbcProfileMergePreparation implements ProfileMergePreparation {
    private final JdbcClient jdbc;
    private final GuestProfileHistory history;

    private static final List<String> AUXILIARY = List.of("player_contact_preferences", "player_telegram_connections",
            "player_telegram_tokens", "player_telegram_onboarding", "marketing_acquisition_db",
            "password_reset_tokens_db", "telegram_campaign_recipients");

    @Override
    public Plan inspect(long sourceId, long accountId) {
        boolean registered = jdbc.sql("SELECT lower(email) NOT LIKE '%@1padel.guest' FROM player_padel_db WHERE id=:id")
                .param("id", sourceId).query(Boolean.class).single();
        var conflicts = Stream.concat(history.conflicts(sourceId, accountId).stream()
                        .filter(code -> !registered || !code.equals("GUEST_CLAIM_RANKING_CONFLICT")),
                extraConflicts(sourceId, accountId, registered).stream()).toList();
        var differences = registered ? List.of("REGISTERED_SOURCE") : List.<String>of();
        return new Plan(conflicts, differences, revision(sourceId, accountId), audit(sourceId, accountId));
    }

    private List<String> extraConflicts(long source, long account, boolean registered) {
        var ownership = jdbc.sql("""
                SELECT 'PROFILE_MERGE_STAFF_ACCOUNT:' || o.id FROM owners_db o
                JOIN player_padel_db p ON lower(p.email)=lower(o.email)
                WHERE p.id IN (:source,:account) ORDER BY o.id
                """).param("source", source).param("account", account).query(String.class).list();
        var registrations = jdbc.sql("""
                SELECT 'PROFILE_MERGE_REGISTRATION:' || s.tournament_id || ':' || s.id || ':' || s.status
                    || ':' || a.id || ':' || a.status
                FROM tournament_registrations_db s JOIN tournament_registrations_db a
                  ON a.tournament_id=s.tournament_id AND a.player_id=:account
                WHERE s.player_id=:source ORDER BY s.tournament_id
                """).param("source", source).param("account", account).query(String.class).list();
        var selfPartner = jdbc.sql("""
                SELECT 'PROFILE_MERGE_SELF_PARTNER:' || tournament_id FROM tournament_registrations_db
                WHERE (player_id=:source AND partner_id=:account) OR (player_id=:account AND partner_id=:source)
                ORDER BY tournament_id
                """).param("source", source).param("account", account).query(String.class).list();
        var ranking = !registered ? List.<String>of() : jdbc.sql("""
                SELECT 'PROFILE_MERGE_RANKING_BASIS:' || r.player_id FROM ranking_db r
                WHERE r.player_id IN (:source,:account) AND (
                    r.partidos_ganados+r.partidos_perdidos > (SELECT count(*) FROM matches_db m
                      WHERE m.ganador_id=r.player_id OR m.perdedor_id=r.player_id)
                    OR (r.puntos<>1000 AND NOT EXISTS(SELECT 1 FROM matches_db m
                      WHERE m.ganador_id=r.player_id OR m.perdedor_id=r.player_id))
                    OR EXISTS(SELECT 1 FROM matches_db m
                      WHERE (m.ganador_id=r.player_id OR m.perdedor_id=r.player_id) AND (
                        (m.set1_equipo1 IS NULL)<>(m.set1_equipo2 IS NULL)
                        OR (m.set2_equipo1 IS NULL)<>(m.set2_equipo2 IS NULL)
                        OR (m.set3_equipo1 IS NULL)<>(m.set3_equipo2 IS NULL))))
                ORDER BY r.player_id
                """).param("source", source).param("account", account).query(String.class).list();
        var feedback = jdbc.sql("""
                SELECT 'PROFILE_MERGE_FEEDBACK_CONFLICT' FROM elo_pilot_feedback_db s
                JOIN elo_pilot_feedback_db a ON a.request_key=s.request_key AND a.player_id=:account
                WHERE s.player_id=:source LIMIT 1
                """).param("source", source).param("account", account).query(String.class).list();
        var handled = Stream.concat(JdbcGuestProfileHistory.REFERENCES.stream(), AUXILIARY.stream()
                        .map(table -> new JdbcGuestProfileHistory.Reference(table, "player_id"))).collect(java.util.stream.Collectors.toSet());
        var unsupported = foreignKeys("player_padel_db").stream().filter(reference -> !handled.contains(reference))
                .filter(reference -> !fingerprint(reference.table(), reference.column(), source, source).isEmpty())
                .map(reference -> "PROFILE_MERGE_UNSUPPORTED_LINK:" + reference.table() + ":" + reference.column()).toList();
        return Stream.of(ownership, registrations, selfPartner, ranking, feedback, unsupported).flatMap(List::stream).toList();
    }

    @Override
    public void lockHistory() {
        jdbc.sql("SET LOCAL lock_timeout='5s'").update();
        // Короткая блокировка предотвращает появление новых связей между проверкой и переносом.
        var tables = Stream.concat(JdbcGuestProfileHistory.REFERENCES.stream().map(JdbcGuestProfileHistory.Reference::table),
                Stream.concat(AUXILIARY.stream(), Stream.concat(foreignKeys("tournament_registrations_db").stream()
                        .map(JdbcGuestProfileHistory.Reference::table), Stream.of("player_padel_db", "guest_profile_claims", "owners_db",
                        "spring_session")))).distinct().sorted().toList();
        jdbc.sql("LOCK TABLE " + String.join(",", tables) + " IN SHARE ROW EXCLUSIVE MODE").update();
    }

    private String revision(long source, long account) {
        var referenceHashes = JdbcGuestProfileHistory.REFERENCES.stream().map(reference -> fingerprint(
                reference.table(), reference.column(), source, account));
        var otherHashes = Stream.concat(AUXILIARY.stream().map(table -> fingerprint(table, "player_id", source, account)),
                Stream.of(fingerprint("player_padel_db", "id", source, account),
                        claimFingerprint(source, account)));
        var children = foreignKeys("tournament_registrations_db").stream().map(reference -> jdbc.sql(
                "SELECT coalesce(md5(string_agg(to_jsonb(c)::text,'' ORDER BY to_jsonb(c)::text)),'') FROM "
                        + reference.table() + " c WHERE " + reference.column() + " IN (SELECT id FROM tournament_registrations_db "
                        + "WHERE player_id IN (:source,:account))")
                .param("source", source).param("account", account).query(String.class).single());
        return sha256(Stream.of(referenceHashes, otherHashes, children).flatMap(stream -> stream).reduce("", (a, b) -> a + ":" + b));
    }

    private List<JdbcGuestProfileHistory.Reference> foreignKeys(String target) {
        return jdbc.sql("""
                SELECT DISTINCT quote_ident(t.relname) AS "table", quote_ident(a.attname) AS "column" FROM pg_constraint c
                JOIN pg_class t ON t.oid=c.conrelid JOIN pg_namespace n ON n.oid=t.relnamespace
                JOIN pg_attribute a ON a.attrelid=t.oid AND a.attnum=c.conkey[1]
                WHERE c.contype='f' AND c.confrelid=CAST(:target AS regclass) AND n.nspname='public'
                ORDER BY "table","column"
                """).param("target", target).query(JdbcGuestProfileHistory.Reference.class).list();
    }

    private String fingerprint(String table, String column, long source, long account) {
        return jdbc.sql("SELECT coalesce(md5(string_agg(to_jsonb(r)::text,'' ORDER BY to_jsonb(r)::text)),'') "
                        + "FROM " + table + " r WHERE " + column + " IN (:source,:account)")
                .param("source", source).param("account", account).query(String.class).single();
    }

    private String claimFingerprint(long source, long account) {
        return jdbc.sql("""
                SELECT coalesce(md5(string_agg(to_jsonb(c)::text,'' ORDER BY to_jsonb(c)::text)),'')
                FROM guest_profile_claims c WHERE guest_id IN (:source,:account) OR account_id IN (:source,:account)
                  OR rejected_account_id IN (:source,:account) OR resolved_player_id IN (:source,:account)
                """).param("source", source).param("account", account).query(String.class).single();
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 unavailable", unavailable);
        }
    }

    private String audit(long source, long account) {
        return jdbc.sql("""
                SELECT (jsonb_build_object('source',jsonb_build_object('id',s.id,'email',s.email,
                    'level',s.nivel_jugador,'side',s.playing_side,'phone',s.telefono,'telegram',s.telegram_username),
                  'account',jsonb_build_object('id',a.id,'email',a.email,'level',a.nivel_jugador,
                    'side',a.playing_side,'phone',a.telefono,'telegram',a.telegram_username),
                  'registrations',(SELECT count(*) FROM tournament_registrations_db WHERE player_id=s.id),
                  'rankings',coalesce((SELECT jsonb_agg(to_jsonb(r)) FROM ranking_db r
                    WHERE r.player_id IN (s.id,a.id)),'[]'::jsonb),
                  'acquisition',coalesce((SELECT jsonb_agg(to_jsonb(m)) FROM marketing_acquisition_db m
                    WHERE m.player_id IN (s.id,a.id)),'[]'::jsonb),
                  'preferences',coalesce((SELECT jsonb_agg(to_jsonb(c)) FROM player_contact_preferences c
                    WHERE c.player_id IN (s.id,a.id)),'[]'::jsonb))
                  || jsonb_build_object('references',CAST(:links AS jsonb)))::text
                FROM player_padel_db s CROSS JOIN player_padel_db a WHERE s.id=:source AND a.id=:account
                """).param("source", source).param("account", account).param("links", referenceCounts(source, account))
                .query(String.class).single();
    }

    private String referenceCounts(long source, long account) {
        String parts = JdbcGuestProfileHistory.REFERENCES.stream().map(reference ->
                "SELECT '" + reference.table() + "." + reference.column() + "' AS relation, "
                        + "count(*) FILTER (WHERE " + reference.column() + "=:source) AS source, "
                        + "count(*) FILTER (WHERE " + reference.column() + "=:account) AS account FROM " + reference.table())
                .collect(java.util.stream.Collectors.joining(" UNION ALL "));
        return jdbc.sql("SELECT jsonb_object_agg(relation,jsonb_build_object('source',source,'account',account))::text FROM ("
                        + parts + ") counts").param("source", source).param("account", account).query(String.class).single();
    }

    @Override
    public void beforeTransfer(long sourceId, long accountId) {
        for (String table : List.of("ranking_db", "marketing_acquisition_db", "player_contact_preferences")) {
            jdbc.sql("DELETE FROM " + table + " s WHERE s.player_id=:source AND EXISTS "
                            + "(SELECT 1 FROM " + table + " a WHERE a.player_id=:account)")
                    .param("source", sourceId).param("account", accountId).update();
        }
        for (String table : List.of("marketing_acquisition_db", "player_contact_preferences")) {
            jdbc.sql("UPDATE " + table + " SET player_id=:account WHERE player_id=:source")
                    .param("source", sourceId).param("account", accountId).update();
        }
        revokeAccess(sourceId);
        jdbc.sql("""
                UPDATE player_telegram_connections SET enabled=false WHERE player_id=:source
                """).param("source", sourceId).update();
        jdbc.sql("""
                UPDATE telegram_campaign_recipients SET state='SKIPPED',reason='PROFILE_MERGED',updated_at=CURRENT_TIMESTAMP
                WHERE player_id=:source AND state IN ('PENDING','RETRY')
                """).param("source", sourceId).update();
    }

    private void revokeAccess(long source) {
        for (String table : List.of("player_telegram_tokens", "player_telegram_onboarding")) {
            jdbc.sql("DELETE FROM " + table + " WHERE player_id=:source").param("source", source).update();
        }
        jdbc.sql("""
                DELETE FROM spring_session WHERE lower(principal_name)=
                  (SELECT lower(email) FROM player_padel_db WHERE id=:source)
                """).param("source", source).update();
    }

    @Override
    public void finish(long sourceId, long accountId, Plan plan, String sideChoice) {
        if (plan.differences().contains("REGISTERED_SOURCE")) {
            rebuildRanking(accountId);
        }
        jdbc.sql("""
                UPDATE guest_profile_claims SET merge_snapshot=CAST(:snapshot AS jsonb),review_revision=:revision,
                    side_resolution=:side WHERE guest_id=:source AND resolved_player_id=:account AND status='MERGED'
                """).param("snapshot", plan.audit()).param("revision", plan.revision()).param("side", sideChoice)
                .param("source", sourceId).param("account", accountId).update();
        jdbc.sql("""
                UPDATE guest_profile_claims SET rejected_account_id=account_id,account_id=NULL,status='REJECTED',
                    review_reason='PROFILE_MERGE_SOURCE_RETIRED',reviewed_at=CURRENT_TIMESTAMP,
                    reviewed_by=(SELECT approved_by FROM guest_profile_claims
                      WHERE guest_id=:source AND resolved_player_id=:account AND status='MERGED')
                WHERE account_id=:source AND approved_at IS NULL
                """).param("source", sourceId).param("account", accountId).update();
    }

    private void rebuildRanking(long account) {
        var id = jdbc.sql("SELECT id FROM ranking_db WHERE player_id=:id").param("id", account).query(Long.class).optional();
        id.ifPresent(rankingId -> {
            var results = jdbc.sql("""
                    SELECT coalesce(ronda,0) AS ronda,set1_equipo1,set1_equipo2,set2_equipo1,set2_equipo2,
                        set3_equipo1,set3_equipo2,ganador_id=:id AS victory FROM matches_db
                    WHERE ganador_id=:id OR perdedor_id=:id ORDER BY coalesce(fecha_fin,created_at),id
                    """).param("id", account).query((r, n) -> new RankingStatistics.Result(new ClassicMatchScore(
                            r.getInt("ronda"), r.getObject("set1_equipo1", Integer.class), r.getObject("set1_equipo2", Integer.class),
                            r.getObject("set2_equipo1", Integer.class), r.getObject("set2_equipo2", Integer.class),
                            r.getObject("set3_equipo1", Integer.class), r.getObject("set3_equipo2", Integer.class)), r.getBoolean("victory"))).list();
            var score = RankingStatistics.replay(results);
            jdbc.sql("""
                    UPDATE ranking_db SET puntos=:points,torneos_jugados=:played,torneos_ganados=:won,
                        partidos_ganados=:wins,partidos_perdidos=:losses,sets_ganados=:setsWon,
                        sets_perdidos=:setsLost,nivel_actual=:level,last_calculated_at=CURRENT_TIMESTAMP,
                        updated_at=CURRENT_TIMESTAMP WHERE id=:id
                    """).param("id", rankingId).param("points", score.puntos()).param("played", score.torneosJugados())
                    .param("won", score.torneosGanados()).param("wins", score.partidosGanados()).param("losses", score.partidosPerdidos())
                    .param("setsWon", score.setsGanados()).param("setsLost", score.setsPerdidos()).param("level", score.nivelActual()).update();
        });
    }
}
