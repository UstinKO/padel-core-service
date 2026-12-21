package com.padle.core.padelcoreservice.controller.test;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.padle.core.application.testtournament.TestTournamentRoster;
import com.padle.core.application.testtournament.TestTournamentRoster.Batch;
import com.padle.core.application.testtournament.TestTournamentRoster.Failed;
import com.padle.core.application.testtournament.TestTournamentRoster.NumberedBatch;
import com.padle.core.application.testtournament.TestTournamentRoster.Stats;
import com.padle.core.application.testtournament.TestTournamentRoster.StorageFailure;
import com.padle.core.application.testtournament.TestTournamentRoster.TournamentInfo;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.web.testtournament.TestTournamentStatsResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import tools.jackson.databind.JsonNode;

@Slf4j
@Controller
@RequestMapping("/test/tournaments")
@RequiredArgsConstructor
public class TestTournamentController {

    private final TournamentService tournamentService;
    private final TestTournamentRoster roster;
    private final TestRegistrationMessages messages;

    @GetMapping
    public String listTournaments(Model model) {
        var tournaments = tournamentService.getAllTournaments();
        var overview = roster.overview(tournaments.stream().map(TournamentDto::getId).toList());
        int registrations = overview.stats().values().stream()
                .mapToInt(stats -> Objects.requireNonNullElse(stats.totalRegistrations(), 0)).sum();
        long active = tournaments.stream()
                .filter(tournament -> List.of("REGISTRO_ABIERTO", "PUBLICADO").contains(tournament.getEstado()))
                .count();
        model.addAttribute("tournaments", tournaments);
        model.addAttribute("statsMap", statsResponses(overview.stats()));
        model.addAttribute("now", LocalDateTime.now());
        model.addAttribute("activeTournamentsCount", active);
        model.addAttribute("totalRegistrations", registrations);
        model.addAttribute("availablePlayersCount", overview.availablePlayers());
        return "test/tournaments";
    }

    @GetMapping("/{tournamentId}/stats")
    @ResponseBody
    public ResponseEntity<TestTournamentStatsResponse> getStats(@PathVariable Long tournamentId) {
        try {
            return ResponseEntity.ok(TestTournamentStatsResponse.from(roster.stats(List.of(tournamentId)).get(tournamentId)));
        } catch (RuntimeException failure) {
            log.error("Ошибка при получении статистики турнира {}", tournamentId, failure);
            return ResponseEntity.internalServerError().build();
        }
    }

    @GetMapping("/stats-all")
    @ResponseBody
    public ResponseEntity<Map<Long, TestTournamentStatsResponse>> getAllStats() {
        try {
            var ids = tournamentService.getAllTournaments().stream().map(TournamentDto::getId).toList();
            return ResponseEntity.ok(statsResponses(roster.stats(ids)));
        } catch (RuntimeException failure) {
            log.error("Ошибка при получении статистики всех турниров", failure);
            return ResponseEntity.internalServerError().build();
        }
    }

    private Map<Long, TestTournamentStatsResponse> statsResponses(Map<Long, Stats> stats) {
        return stats.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                entry -> TestTournamentStatsResponse.from(entry.getValue())));
    }

    @GetMapping("/{tournamentId}/stats-enhanced")
    @ResponseBody
    public ResponseEntity<Reply> getEnhancedStats(@PathVariable Long tournamentId) {
        try {
            var counts = roster.enhancedStats(tournamentId);
            return ResponseEntity.ok(new EnhancedStatsReply(true, counts.totalPairs(), counts.totalPlayers(),
                    counts.confirmedPlayers(), counts.confirmedPairs()));
        } catch (RuntimeException failure) {
            log.error("Ошибка при получении расширенной статистики турнира {}", tournamentId, failure);
            return ResponseEntity.internalServerError().body(new ErrorReply(false, failure.getMessage()));
        }
    }

    @PostMapping("/{tournamentId}/register-test-players")
    @ResponseBody
    public ResponseEntity<Reply> registerTestPlayers(@PathVariable Long tournamentId,
                                                      @RequestParam(defaultValue = "25") int count,
                                                      @RequestParam(defaultValue = "1") int startId) {
        try {
            return roster.registerNumbered(tournamentId, count, startId)
                    .map(result -> ResponseEntity.<Reply>ok(numberedReply(tournamentId, count, result)))
                    .orElseGet(() -> missingTournament(tournamentId));
        } catch (RuntimeException failure) {
            return batchFailure(tournamentId, failure);
        }
    }

    @PostMapping("/{tournamentId}/register-real-players")
    @ResponseBody
    public ResponseEntity<Reply> registerRealPlayers(@PathVariable Long tournamentId,
                                                      @RequestBody SelectedPlayers request) {
        List<Long> playerIds = request.playerIds().stream().map(this::selectedPlayerId).toList();
        if (playerIds.isEmpty()) {
            return ResponseEntity.badRequest().body(new ErrorReply(false, "Не указаны игроки для регистрации"));
        }
        try {
            return roster.registerSelected(tournamentId, playerIds)
                    .map(batch -> ResponseEntity.<Reply>ok(selectedReply(tournamentId, playerIds.size(), batch)))
                    .orElseGet(() -> missingTournament(tournamentId));
        } catch (RuntimeException failure) {
            return batchFailure(tournamentId, failure);
        }
    }

    private long selectedPlayerId(JsonNode value) {
        if (!value.isInt()) {
            throw new IllegalArgumentException("Для регистрации требуется целочисленный ID игрока");
        }
        return value.asLong();
    }

    @PostMapping("/{tournamentId}/clear-test-players")
    @ResponseBody
    public ResponseEntity<Reply> clearTestPlayers(@PathVariable Long tournamentId,
                                                   @RequestParam(defaultValue = "50") int maxPlayerId) {
        try {
            var cleared = roster.clear(tournamentId, maxPlayerId);
            return ResponseEntity.ok(new ClearedReply(true, cleared.count(),
                    "Удалено " + cleared.count() + " тестовых регистраций",
                    TestTournamentStatsResponse.from(cleared.stats())));
        } catch (RuntimeException failure) {
            if (failure instanceof StorageFailure storage && storage.linkedHistory()) {
                return ResponseEntity.status(409).body(new RegistrationError(false, "linked_history",
                        messages.message("linked_history"), null));
            }
            return ResponseEntity.internalServerError().body(technical(tournamentId, failure));
        }
    }

    private ResponseEntity<Reply> missingTournament(long tournamentId) {
        return ResponseEntity.badRequest().body(new ErrorReply(false, "Турнир с ID " + tournamentId + " не найден"));
    }

    private ResponseEntity<Reply> batchFailure(long tournamentId, RuntimeException failure) {
        log.error("Ошибка при массовой регистрации в турнире {}", tournamentId, failure);
        return ResponseEntity.internalServerError().body(new ErrorReply(false, "Ошибка: " + failure.getMessage()));
    }

    private NumberedReply numberedReply(long id, int count, NumberedBatch result) {
        var batch = result.batch();
        return new NumberedReply(true, "Тестовая регистрация завершена",
                LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                id, count, batch.registered().size(), batch.alreadyRegistered(), batch.failures().size(),
                result.tournament(), registeredPlayers(batch), failures(id, batch),
                TestTournamentStatsResponse.from(batch.stats()));
    }

    private SelectedReply selectedReply(long id, int count, Batch batch) {
        var waitlisted = batch.waitlisted().stream()
                .map(player -> new WaitlistedReply(true, player.playerId(), "WAITLIST",
                        player.waitlistPosition(), player.timestamp())).toList();
        var warning = waitlisted.isEmpty() ? null
                : "Турнир заполнен. " + waitlisted.size() + " игроков добавлены в резерв.";
        return new SelectedReply(true, "Регистрация завершена", id, count, batch.registered().size(),
                waitlisted.size(), batch.alreadyRegistered(), batch.failures().size(), registeredPlayers(batch),
                waitlisted, failures(id, batch), TestTournamentStatsResponse.from(batch.stats()), warning);
    }

    private List<RegisteredReply> registeredPlayers(Batch batch) {
        return batch.registered().stream().map(player -> new RegisteredReply(true, player.playerId(),
                "REGISTERED", player.position(), player.timestamp())).toList();
    }

    private List<PlayerError> failures(long tournamentId, Batch batch) {
        return batch.failures().stream().map(failure -> playerError(tournamentId, failure)).toList();
    }

    private PlayerError playerError(long tournamentId, Failed failure) {
        if (failure.technical()) {
            var details = technical(tournamentId, failure.failure());
            return new TechnicalPlayerError(false, failure.playerId(), details.code(), details.message(),
                    details.requestId(), "exception", details.message());
        }
        log.error("Ошибка при регистрации игрока {} в турнире {}", failure.playerId(), tournamentId, failure.failure());
        return new UnexpectedPlayerError(failure.playerId(), failure.failure().getMessage());
    }

    private RegistrationError technical(long tournamentId, RuntimeException failure) {
        Throwable cause = failure instanceof StorageFailure storage ? storage.getCause() : failure;
        String sqlState = failure instanceof StorageFailure storage ? storage.sqlState() : null;
        String requestId = messages.reportFailure(tournamentId, cause, sqlState);
        return new RegistrationError(false, "technical", messages.message("technical"), requestId);
    }

    private interface Reply {}
    private interface PlayerError {}

    record SelectedPlayers(List<JsonNode> playerIds) {}
    record ErrorReply(boolean success, String message) implements Reply {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record RegistrationError(boolean success, String code, String message, String requestId) implements Reply {}

    record TechnicalPlayerError(boolean success, long playerId, String code, String message, String requestId,
                                String reason, String error) implements PlayerError {}
    record UnexpectedPlayerError(long playerId, String error) implements PlayerError {}
    record RegisteredReply(boolean success, long playerId, String status, int position, String timestamp) {}
    record WaitlistedReply(boolean success, long playerId, String status, int waitlistPosition, String timestamp) {}
    record EnhancedStatsReply(boolean success, int totalPairs, int totalPlayers, int confirmedPlayers,
                              int confirmedPairs) implements Reply {}
    record ClearedReply(boolean success, int deletedCount, String message,
                        TestTournamentStatsResponse tournamentStats) implements Reply {}
    record NumberedReply(boolean success, String message, String timestamp, long tournamentId, int requestedCount,
                         int successfullyRegistered, int alreadyRegistered, int errors, TournamentInfo tournamentInfo,
                         List<RegisteredReply> registeredPlayers, List<PlayerError> errorDetails,
                         TestTournamentStatsResponse tournamentStats) implements Reply {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SelectedReply(boolean success, String message, long tournamentId, int requestedCount,
                         int successfullyRegistered, int waitlistCount, int alreadyRegistered, int errors,
                         List<RegisteredReply> registeredPlayers, List<WaitlistedReply> waitlistedPlayers,
                         List<PlayerError> errorDetails, TestTournamentStatsResponse tournamentStats,
                         String warning) implements Reply {}
}
