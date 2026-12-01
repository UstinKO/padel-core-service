package com.padle.core.persistence.publication;

import com.padle.core.application.publication.TournamentSocialDraftSource;
import com.padle.core.application.tournament.AmericanoFinalOrder;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcTournamentSocialDraftSource implements TournamentSocialDraftSource {

    private final JdbcClient jdbc;

    @Override
    public Optional<PlayoffFinal> findCompletedFinal(long tournamentId) {
        return jdbc.sql("""
                WITH finals AS (
                    SELECT m.*, count(*) OVER () AS final_count
                    FROM americano_matches_db m JOIN americano_rounds_db r ON r.id = m.round_id
                    WHERE m.tournament_id = :id AND r.phase = 'PLAYOFF' AND m.playoff_stage = 'FINAL'
                )
                SELECT f.team1_games, f.team2_games, a.nombre || ' ' || a.apellido AS team1_player1,
                       CASE WHEN f.team1_player2_id IS NULL THEN t1.player2_name
                            ELSE b.nombre || ' ' || b.apellido END AS team1_player2,
                       c.nombre || ' ' || c.apellido AS team2_player1,
                       CASE WHEN f.team2_player2_id IS NULL THEN t2.player2_name
                            ELSE d.nombre || ' ' || d.apellido END AS team2_player2
                FROM finals f
                LEFT JOIN player_padel_db a ON a.id = f.team1_player1_id
                LEFT JOIN player_padel_db b ON b.id = f.team1_player2_id
                LEFT JOIN player_padel_db c ON c.id = f.team2_player1_id
                LEFT JOIN player_padel_db d ON d.id = f.team2_player2_id
                LEFT JOIN americano_teams_db t1 ON t1.id = f.team1_id
                LEFT JOIN americano_teams_db t2 ON t2.id = f.team2_id
                WHERE f.final_count = 1 AND f.status = 'COMPLETED'
                """)
                .param("id", tournamentId).query(PlayoffFinal.class).optional();
    }

    @Override
    public Optional<Long> findFinishedKingRun(long tournamentId) {
        return jdbc.sql("""
                SELECT id FROM (
                    SELECT id, is_finished, is_active FROM tournament_king_of_court_db
                    WHERE tournament_id = :id ORDER BY is_active DESC, id DESC LIMIT 1
                ) selected WHERE is_finished AND NOT is_active
                """)
                .param("id", tournamentId).query(Long.class).optional();
    }

    @Override
    public Optional<AmericanoFinalOrder> findAmericanoOrder(long tournamentId) {
        return jdbc.sql("""
                SELECT americano_final_order FROM tournaments_db
                WHERE id = :id AND americano_final_order IS NOT NULL
                """)
                .param("id", tournamentId).query(String.class).optional().map(AmericanoFinalOrder::valueOf);
    }
}
