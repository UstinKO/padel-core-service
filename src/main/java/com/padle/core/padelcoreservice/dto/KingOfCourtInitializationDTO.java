package com.padle.core.padelcoreservice.dto;

import java.time.LocalDateTime;

public record KingOfCourtInitializationDTO(
        Long id,
        TournamentReference tournament,
        Integer maxCourts,
        Integer calibrationRounds,
        Integer currentRound,
        Boolean isActive,
        Boolean isFinished,
        String youtubeLink,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public record TournamentReference(Long id) {
    }
}
