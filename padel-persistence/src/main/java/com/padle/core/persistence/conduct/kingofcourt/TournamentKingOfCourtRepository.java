package com.padle.core.persistence.conduct.kingofcourt;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TournamentKingOfCourtRepository extends JpaRepository<TournamentKingOfCourt, Long> {

    // Возвращаем список, так как для одного турнира может быть несколько KingOfCourt
    List<TournamentKingOfCourt> findAllByTournamentId(Long tournamentId);

    Optional<TournamentKingOfCourt> findFirstByTournamentIdOrderByIsActiveDescIdDesc(Long tournamentId);

    interface CardRun {
        Long getId();
        Boolean getIsActive();
    }

    Optional<CardRun> findFirstCardRunByTournamentIdOrderByIsActiveDescIdDesc(Long tournamentId);

    @Query("SELECT k.id FROM TournamentKingOfCourt k WHERE k.tournament.id = :id AND k.isActive = true")
    List<Long> findActiveIdsForTournament(@Param("id") Long tournamentId);

    @Query("SELECT CASE WHEN COUNT(k) > 0 THEN true ELSE false END FROM TournamentKingOfCourt k WHERE k.tournament.id = :tournamentId AND k.isActive = true")
    boolean existsActiveByTournamentId(@Param("tournamentId") Long tournamentId);

    List<TournamentKingOfCourt> findAllByTournamentIdAndIsActiveTrue(Long tournamentId);
}