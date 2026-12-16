package com.padle.core.web.conduct.kingofcourt;

import com.padle.core.web.conduct.kingofcourt.KingOfCourtRead.DebugInfo;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/king-of-court")
@RequiredArgsConstructor
@Slf4j
public class KingOfCourtApiController {

    private final KingOfCourtRead reads;

    /**
     * Получение текущего состояния турнира
     */
    @GetMapping("/tournaments/{kingId}/state")
    public ResponseEntity<KingOfCourtStateDTO> getTournamentState(@PathVariable Long kingId) {
        log.debug("Getting state for King of Court: {}", kingId);
        return ResponseEntity.ok(reads.getTournamentState(kingId));
    }

    /**
     * Получение рейтинга
     */
    @GetMapping("/tournaments/{kingId}/ranking")
    public ResponseEntity<List<PlayerStatsDTO>> getRanking(@PathVariable Long kingId) {
        return ResponseEntity.ok(reads.getRanking(kingId));
    }

    /**
     * Получение истории игрока
     */
    @GetMapping("/tournaments/{kingId}/players/{playerId}/history")
    public ResponseEntity<List<MatchHistoryDTO>> getPlayerHistory(
            @PathVariable Long kingId,
            @PathVariable Long playerId) {

        log.debug("Getting history for player: {} in tournament: {}", playerId, kingId);
        return ResponseEntity.ok(reads.getPlayerHistory(kingId, playerId));
    }

    /**
     * Проверка состава и статистики проведения
     */
    @GetMapping("/debug/tournaments/{kingId}/check-players")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'ORGANIZER')")
    public ResponseEntity<DebugInfo> debugCheckPlayers(@PathVariable Long kingId) {
        log.info("DEBUG: Checking players for King of Court: {}", kingId);

        return ResponseEntity.ok(reads.debugCheckPlayers(kingId));
    }

    /**
     * Простой ping для проверки работоспособности
     */
    @GetMapping("/ping")
    public ResponseEntity<String> ping() {
        return ResponseEntity.ok("pong");
    }

    @PostMapping("/tournaments/{kingId}/rollback")
    @PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")
    public ResponseEntity<Void> legacyResetRound(@PathVariable Long kingId) {
        // An old tab must reload to confirm a specific round and the scores that will be cleared.
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Reload the tournament to reset its current round");
    }
}
