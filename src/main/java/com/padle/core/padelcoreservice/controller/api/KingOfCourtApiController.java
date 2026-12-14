package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.RawStats;
import com.padle.core.padelcoreservice.dto.KingOfCourtInitializationDTO;
import com.padle.core.padelcoreservice.dto.KingOfCourtStateDTO;
import com.padle.core.padelcoreservice.dto.MatchHistoryDTO;
import com.padle.core.padelcoreservice.dto.MatchResultRequest;
import com.padle.core.padelcoreservice.dto.PlayerStatsDTO;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.KingOfCourtMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/king-of-court")
@RequiredArgsConstructor
@Slf4j
public class KingOfCourtApiController {

    private final KingOfCourtService kingOfCourtService;
    private final KingOfCourtMapper mapper;
    private final TournamentAccessService tournamentAccessService;
    private final TournamentConductHistory conductHistory;
    private final MessageSource messages;

    /**
     * Инициализация турнира "Король Корта"
     */
    @PostMapping("/tournaments/{tournamentId}/initialize")
    @PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")
    public ResponseEntity<KingOfCourtInitializationDTO> initializeKingOfCourt(
            @PathVariable Long tournamentId,
            @Valid @RequestBody InitializeKingOfCourtRequest request,
            @AuthenticationPrincipal Owner currentOwner) {

        log.info("Initializing King of Court for tournament: {} with maxCourts: {}, calibrationRounds: {}",
                tournamentId, request.getMaxCourts(), request.getCalibrationRounds());

        try {
            var king = kingOfCourtService.initializeTournament(
                    currentOwner,
                    tournamentId,
                    request.getMaxCourts(),
                    request.getCalibrationRounds()
            );
            return ResponseEntity.ok(mapper.toInitializationDTO(king));
        } catch (InvalidStateException | ResourceNotFoundException | AccessDeniedException
                 | ResponseStatusException | DataAccessException | TransactionException e) {
            log.error("Error initializing King of Court", e);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /**
     * Получение текущего состояния турнира
     */
    @GetMapping("/tournaments/{kingId}/state")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<KingOfCourtStateDTO> getTournamentState(@PathVariable Long kingId) {
        log.debug("Getting state for King of Court: {}", kingId);
        KingOfCourtStateDTO state = kingOfCourtService.getCurrentState(kingId);
        state.setConductVersion(conductHistory.revision(state.getTournamentId()));
        return ResponseEntity.ok(state);
    }

    /**
     * Получение рейтинга
     */
    @GetMapping("/tournaments/{kingId}/ranking")
    public ResponseEntity<List<PlayerStatsDTO>> getRanking(@PathVariable Long kingId) {
        return ResponseEntity.ok(kingOfCourtService.getRanking(kingId));
    }

    /**
     * Сохранение результата матча
     */
    @PostMapping("/matches/result")
    @PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")
    public ResponseEntity<?> saveMatchResult(@Valid @RequestBody MatchResultRequest request,
                                             @AuthenticationPrincipal Owner currentOwner) {
        log.info("Saving match result: {}", request);
        tournamentAccessService.assertCanManageKingRound(currentOwner, request.getRoundId());

        kingOfCourtService.saveMatchResult(
                request.getRoundId(),
                request.getCourtNumber(),
                request.getWinners(),
                request.getLosers(),
                request.getWinnersScore(),
                request.getLosersScore(),
                Boolean.FALSE.equals(request.getManualWinners())
        );

        return ResponseEntity.ok().build();
    }

    /**
     * Переход к следующему раунду
     */
    @PostMapping("/tournaments/{kingId}/next-round")
    @PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")
    public ResponseEntity<?> nextRound(@PathVariable Long kingId, @AuthenticationPrincipal Owner currentOwner) {
        log.info("Moving to next round for tournament: {}", kingId);
        tournamentAccessService.assertCanManageKing(currentOwner, kingId);
        kingOfCourtService.nextRound(kingId);
        return ResponseEntity.ok().build();
    }

    /**
     * Завершение турнира
     */
    @PostMapping("/tournaments/{kingId}/finish")
    @PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")
    public ResponseEntity<?> finishTournament(@PathVariable Long kingId, @AuthenticationPrincipal Owner currentOwner) {
        log.info("Finishing tournament: {}", kingId);
        tournamentAccessService.assertCanManageKing(currentOwner, kingId);
        kingOfCourtService.finishTournament(kingId);
        return ResponseEntity.ok().build();
    }

    /**
     * Обновление YouTube ссылки
     */
    @PostMapping("/tournaments/{kingId}/youtube")
    @PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")
    public ResponseEntity<?> updateYoutubeLink(@PathVariable Long kingId,
                                               @RequestParam String youtubeLink,
                                               @AuthenticationPrincipal Owner currentOwner) {
        log.info("Updating YouTube link for tournament: {}", kingId);
        tournamentAccessService.assertCanManageKing(currentOwner, kingId);
        kingOfCourtService.updateYoutubeLink(kingId, youtubeLink);
        return ResponseEntity.ok().build();
    }

    /**
     * Получение истории игрока
     */
    @GetMapping("/tournaments/{kingId}/players/{playerId}/history")
    public ResponseEntity<List<MatchHistoryDTO>> getPlayerHistory(
            @PathVariable Long kingId,
            @PathVariable Long playerId) {

        log.debug("Getting history for player: {} in tournament: {}", playerId, kingId);
        List<MatchHistoryDTO> history = kingOfCourtService.getPlayerMatchHistory(kingId, playerId);
        return ResponseEntity.ok(history);
    }

    /**
     * Обновление результата матча
     */
    @PutMapping("/matches/result/{resultId}")
    @PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")
    public ResponseEntity<?> updateMatchResult(
            @PathVariable Long resultId,
            @Valid @RequestBody MatchResultRequest request,
            @AuthenticationPrincipal Owner currentOwner) {

        log.info("Updating match result with id: {}", resultId);
        tournamentAccessService.assertCanManageKingResult(currentOwner, resultId);

        kingOfCourtService.updateMatchResult(
                resultId,
                request.getCourtNumber(),
                request.getWinners(),
                request.getLosers(),
                request.getWinnersScore(),
                request.getLosersScore(),
                Boolean.FALSE.equals(request.getManualWinners())
        );

        return ResponseEntity.ok().build();
    }

    /**
     * DEBUG: Проверка игроков в турнире (исправлено)
     */
    @GetMapping("/debug/tournaments/{kingId}/check-players")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'ORGANIZER')")
    public ResponseEntity<DebugInfo> debugCheckPlayers(@PathVariable Long kingId) {
        log.info("DEBUG: Checking players for King of Court: {}", kingId);

        try {
            KingOfCourtStateDTO state = kingOfCourtService.getCurrentState(kingId);
            List<PlayerStatsDTO> stats = kingOfCourtService.getPlayerStats(kingId);

            List<List<Number>> rawStats = kingOfCourtService.getRawPlayerStats(kingId).stream()
                    .map(this::rawStatsRow)
                    .toList();

            DebugInfo info = new DebugInfo(
                    state,
                    stats,
                    rawStats,
                    String.format("Players in ranking: %d, Players in stats: %d, Raw stats: %d",
                            state.getRanking() != null ? state.getRanking().size() : 0,
                            stats != null ? stats.size() : 0,
                            rawStats != null ? rawStats.size() : 0)
            );

            return ResponseEntity.ok(info);
        } catch (InvalidStateException | ResourceNotFoundException | DataAccessException | TransactionException e) {
            log.error("Debug error", e);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    private List<Number> rawStatsRow(RawStats stats) {
        return List.of(stats.id(), stats.kingId(), stats.playerId(), stats.totalPoints(), stats.bonusPoints(),
                stats.gamesPlayed(), stats.wins(), stats.losses());
    }

    /**
     * Простой ping для проверки работоспособности
     */
    @GetMapping("/ping")
    public ResponseEntity<String> ping() {
        return ResponseEntity.ok("pong");
    }

    @PostMapping("/rounds/{roundId}/reset")
    @PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")
    public ResponseEntity<Void> resetRound(@PathVariable Long roundId, @RequestParam long expectedConductVersion,
                                           @AuthenticationPrincipal Owner currentOwner) {
        tournamentAccessService.assertCanManageKingRound(currentOwner, roundId);
        kingOfCourtService.resetRound(roundId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/tournaments/{kingId}/rollback")
    @PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")
    public ResponseEntity<Void> legacyResetRound(@PathVariable Long kingId) {
        // An old tab must reload to confirm a specific round and the scores that will be cleared.
        throw new ResponseStatusException(HttpStatus.CONFLICT, "Reload the tournament to reset its current round");
    }

    @ExceptionHandler(InvalidStateException.class)
    public ResponseEntity<Map<String, String>> invalidState(InvalidStateException exception, Locale locale) {
        String message = messages.getMessage(exception.getMessage(), null, exception.getMessage(), locale);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", message));
    }

    /**
     * DTO для запроса инициализации
     */
    public static class InitializeKingOfCourtRequest {
        @NotNull(message = "Max courts is required")
        @Min(value = 1, message = "Max courts must be at least 1")
        private Integer maxCourts;

        @NotNull(message = "Calibration rounds is required")
        @Min(value = 0, message = "Calibration rounds must be at least 0")
        private Integer calibrationRounds;

        public Integer getMaxCourts() {
            return maxCourts;
        }

        public void setMaxCourts(Integer maxCourts) {
            this.maxCourts = maxCourts;
        }

        public Integer getCalibrationRounds() {
            return calibrationRounds;
        }

        public void setCalibrationRounds(Integer calibrationRounds) {
            this.calibrationRounds = calibrationRounds;
        }
    }

    /**
     * DTO для отладочной информации (исправлено)
     */
    public record DebugInfo(
            KingOfCourtStateDTO state,
            List<PlayerStatsDTO> playerStats,
            List<List<Number>> rawPlayerStats,
            String message
    ) {
    }
}