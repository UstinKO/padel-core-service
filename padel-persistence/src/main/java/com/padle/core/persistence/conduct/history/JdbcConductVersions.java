package com.padle.core.persistence.conduct.history;

import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductSnapshots.Target;
import com.padle.core.application.conduct.history.ConductVersions;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class JdbcConductVersions implements ConductVersions {
    private static final RowMapper<Version> VERSION_MAPPER = (rs, n) -> new Version(
            rs.getLong("id"), rs.getObject("recorded_at", OffsetDateTime.class), rs.getString("actor_name"),
            ConductAction.valueOf(rs.getString("action")), rs.getObject("subject_id", Long.class),
            rs.getObject("round_number", Integer.class), rs.getObject("court_number", Integer.class),
            rs.getString("stage"), rs.getObject("restored_from", Long.class));
    private static final String VERSION_COLUMNS =
            "id, recorded_at, actor_name, action, subject_id, round_number, court_number, stage, restored_from";

    private final JdbcClient jdbc;

    @Override
    public List<Version> list(long tournamentId) {
        return jdbc.sql("SELECT " + VERSION_COLUMNS + """
                 FROM tournament_conduct_history WHERE tournament_id = :id ORDER BY id DESC
                """).param("id", tournamentId).query(VERSION_MAPPER).list();
    }

    @Override
    public long revision(long tournamentId) {
        return jdbc.sql("SELECT COALESCE(max(id), 0) FROM tournament_conduct_history WHERE tournament_id = :id")
                .param("id", tournamentId).query(Long.class).single();
    }

    @Override
    public Optional<StoredVersion> find(long tournamentId, long versionId) {
        return jdbc.sql("SELECT " + VERSION_COLUMNS + """
                 , snapshot, registrations, schema_version FROM tournament_conduct_history
                 WHERE tournament_id = :id AND id = :version
                """).param("id", tournamentId).param("version", versionId)
                .query((rs, n) -> new StoredVersion(VERSION_MAPPER.mapRow(rs, n),
                        rs.getString("snapshot"), rs.getString("registrations"), rs.getInt("schema_version")))
                .optional();
    }

    @Override
    public boolean alreadyRecorded(long tournamentId, long ownerId, UUID key) {
        return jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM tournament_conduct_history
                    WHERE tournament_id = :id AND actor_id = :actor AND request_key = :key)
                """).param("id", tournamentId).param("actor", ownerId).param("key", key)
                .query(Boolean.class).single();
    }

    @Override
    public long append(NewVersion version) {
        Target target = version.target();
        return jdbc.sql("""
                INSERT INTO tournament_conduct_history
                    (tournament_id, actor_id, actor_name, action, subject_id, round_number, court_number,
                     stage, restored_from, request_key, snapshot, registrations)
                VALUES (:id, :actor, :name, :action, :subject, :round, :court, :stage, :source,
                        :key, CAST(:snapshot AS jsonb), CAST(:registrations AS jsonb))
                RETURNING id
                """)
                .param("id", version.tournamentId()).param("actor", version.actorId())
                .param("name", version.actorName()).param("action", version.action().name())
                .param("subject", version.subjectId()).param("round", target.roundNumber())
                .param("court", target.courtNumber()).param("stage", target.stage())
                .param("source", version.restoredFrom()).param("key", version.requestKey())
                .param("snapshot", version.snapshot()).param("registrations", version.registrations())
                .query(Long.class).single();
    }

    @Override
    public List<PointsAuditEntry> pointsAudit(long tournamentId) {
        return jdbc.sql("""
                WITH versions AS (
                    SELECT id, recorded_at, actor_name, action,
                           snapshot->'tournament_additional_points' AS entries,
                           LAG(snapshot->'tournament_additional_points') OVER (ORDER BY id) AS previous
                    FROM tournament_conduct_history WHERE tournament_id = :id
                )
                SELECT v.recorded_at, v.actor_name, v.action, entry.*,
                       concat_ws(' ', p.nombre, p.apellido) AS player_name
                FROM versions v
                CROSS JOIN LATERAL jsonb_populate_recordset(NULL::tournament_additional_points, v.entries) entry
                JOIN player_padel_db p ON p.id = entry.player_id
                WHERE v.action IN ('ADD_POINTS', 'EDIT_POINTS', 'CANCEL_POINTS')
                  AND NOT EXISTS (
                      SELECT FROM jsonb_array_elements(v.previous) previous(item)
                      WHERE previous.item = to_jsonb(entry)
                  )
                ORDER BY v.id DESC
                """).param("id", tournamentId).query((rs, row) -> new PointsAuditEntry(
                rs.getObject("recorded_at", OffsetDateTime.class), rs.getString("actor_name"),
                rs.getString("action"), rs.getString("player_name"), rs.getInt("round_number"),
                rs.getInt("delta"), rs.getString("note"))).list();
    }
}
