package com.padle.core.persistence.registration;

import com.padle.core.application.registration.SoloRosterOperations;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcSoloRosterOperations implements SoloRosterOperations {
    private final JdbcClient jdbc;

    @Override
    public Optional<Saved> find(long tournamentId, UUID requestId) {
        return jdbc.sql("""
                SELECT request_hash, result FROM solo_roster_operations_db
                WHERE tournament_id = :event AND request_id = :request
                """).param("event", tournamentId).param("request", requestId)
                .query((rs, n) -> new Saved(rs.getString("request_hash"), rs.getString("result"))).optional();
    }

    @Override
    public void save(NewOperation operation) {
        jdbc.sql("""
                INSERT INTO solo_roster_operations_db
                    (tournament_id, request_id, actor_id, action, request_hash, result, before_state, after_state)
                VALUES (:event, :request, :actor, :action, :hash, :result, :before, :after)
                """)
                .param("event", operation.tournamentId()).param("request", operation.requestId())
                .param("actor", operation.actorId()).param("action", operation.action().name())
                .param("hash", operation.hash()).param("result", operation.result())
                .param("before", operation.before()).param("after", operation.after()).update();
    }

    @Override
    public List<History> history(long tournamentId) {
        return jdbc.sql("""
                SELECT request_id, action, actor_id, created_at, before_state, after_state
                FROM solo_roster_operations_db WHERE tournament_id = :event ORDER BY created_at DESC LIMIT 100
                """).param("event", tournamentId)
                .query((rs, n) -> new History(rs.getObject("request_id", UUID.class), rs.getString("action"),
                        rs.getLong("actor_id"), rs.getTimestamp("created_at").toLocalDateTime(),
                        rs.getString("before_state"), rs.getString("after_state"))).list();
    }
}
