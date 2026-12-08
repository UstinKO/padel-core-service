package com.padle.core.persistence.conduct.kingofcourt;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface KingOfCourtMatchResultRepository extends JpaRepository<KingOfCourtMatchResult, Long> {

    @EntityGraph(attributePaths = {"court", "winner1", "winner2", "loser1", "loser2"})
    List<KingOfCourtMatchResult> findByCourtRoundId(Long roundId);
}
