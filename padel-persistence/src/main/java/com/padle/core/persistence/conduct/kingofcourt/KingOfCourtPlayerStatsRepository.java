package com.padle.core.persistence.conduct.kingofcourt;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.RawStats;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface KingOfCourtPlayerStatsRepository extends JpaRepository<KingOfCourtPlayerStats, Long> {

    @EntityGraph(attributePaths = {"player"})
    Optional<KingOfCourtPlayerStats> findByTournamentKingIdAndPlayerId(Long kingId, Long playerId);

    @EntityGraph(attributePaths = {"player"})
    @Query("SELECT s FROM KingOfCourtPlayerStats s WHERE s.tournamentKing.id = :kingId ORDER BY s.totalPoints DESC")
    List<KingOfCourtPlayerStats> findRanking(@Param("kingId") Long kingId);

    long countByTournamentKingId(Long kingId);

    @Query("""
            SELECT new com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct$RawStats(
                s.id, s.tournamentKing.id, s.player.id, s.totalPoints, s.bonusPoints, s.gamesPlayed, s.wins, s.losses)
            FROM KingOfCourtPlayerStats s WHERE s.tournamentKing.id = :kingId
            """)
    List<RawStats> findRawStats(@Param("kingId") Long kingId);
}
