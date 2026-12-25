package com.padle.core.persistence.identity;

import com.padle.core.application.identity.PlayerNameInventory;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class JdbcPlayerNameInventory implements PlayerNameInventory {
    private final JdbcClient jdbc;

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot read() {
        var profiles = jdbc.sql("""
                SELECT p.id,p.nombre,p.apellido,p.activo,
                       lower(p.email) LIKE '%@1padel.guest' AS guest,
                       guest_claim_canonical_id(p.id)<>p.id AS merged,
                       coalesce(r.total,0) AS registrations
                FROM player_padel_db p
                LEFT JOIN (SELECT player_id,count(*) total FROM tournament_registrations_db GROUP BY player_id) r
                  ON r.player_id=p.id
                ORDER BY p.id
                """).query((rs, row) -> new Profile(rs.getLong("id"), rs.getString("nombre"), rs.getString("apellido"),
                rs.getBoolean("activo"), rs.getBoolean("guest"), rs.getBoolean("merged"), rs.getLong("registrations"))).list();
        var detached = jdbc.sql("""
                SELECT award_year,category,guest_candidate_key,display_name
                FROM community_award_guest_candidate ORDER BY award_year,category,guest_candidate_key
                """).query((rs, row) -> new DetachedCandidate(rs.getInt("award_year"), rs.getString("category"),
                rs.getString("guest_candidate_key"), rs.getString("display_name"))).list();
        return new Snapshot(profiles, detached);
    }
}
