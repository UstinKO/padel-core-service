package com.padle.core.persistence.conduct.kingofcourt;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface KingOfCourtMatchResultRepository extends JpaRepository<KingOfCourtMatchResult, Long> {
}