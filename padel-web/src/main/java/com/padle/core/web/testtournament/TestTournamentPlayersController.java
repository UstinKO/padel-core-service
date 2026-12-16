package com.padle.core.web.testtournament;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.padle.core.application.testtournament.TestPlayerRegistrationCleanup;
import com.padle.core.application.testtournament.TestTournamentPlayers;
import com.padle.core.application.testtournament.TestTournamentPlayers.Player;
import com.padle.core.application.testtournament.TestTournamentPlayers.PlayerInput;
import com.padle.core.application.testtournament.TestTournamentPlayers.StorageFailure;
import com.padle.core.application.testtournament.TestTournamentPlayers.TestPlayer;
import com.padle.core.application.tournament.TournamentCardStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/test/tournaments")
public class TestTournamentPlayersController {
    private static final Logger LOGGER = LoggerFactory.getLogger(TestTournamentPlayersController.class);

    private final TestTournamentPlayers players;
    private final TournamentCardStore tournaments;
    private final TestPlayerRegistrationCleanup registrations;

    public TestTournamentPlayersController(TestTournamentPlayers players, TournamentCardStore tournaments,
                                           TestPlayerRegistrationCleanup registrations) {
        this.players = players;
        this.tournaments = tournaments;
        this.registrations = registrations;
    }

    @GetMapping("/available-players")
    public ResponseEntity<Response> getAvailablePlayers(@RequestParam(required = false) Long tournamentId) {
        if (tournamentId == null) {
            return ResponseEntity.ok(new PlayersWithMessage(true, List.of(), 0, "Не указан ID турнира"));
        }
        try {
            var available = players.allPlayers();
            return ResponseEntity.ok(new PlayersWithMessage(true, available, available.size(),
                    "Показаны все игроки из базы (включая уже зарегистрированных)"));
        } catch (StorageFailure failure) {
            return failure(HttpStatus.INTERNAL_SERVER_ERROR, "Ошибка: ", failure, "Ошибка при получении списка игроков");
        }
    }

    @GetMapping("/available-players-for-pairs")
    public ResponseEntity<Response> getAvailablePlayersForPairs(@RequestParam Long tournamentId) {
        try {
            var available = players.availablePlayersForPairs(tournamentId);
            return ResponseEntity.ok(new PlayersWithMessage(true, available, available.size(),
                    "Найдено игроков: " + available.size()));
        } catch (StorageFailure failure) {
            return failure(HttpStatus.INTERNAL_SERVER_ERROR, "Ошибка: ", failure, "Ошибка получения игроков для пар");
        }
    }

    @GetMapping("/search-players")
    public ResponseEntity<Response> searchPlayers(
            @RequestParam String query, @RequestParam(required = false) Long tournamentId) {
        try {
            return ResponseEntity.ok(new PlayersList<>(players.search(query)));
        } catch (StorageFailure failure) {
            return failure(HttpStatus.INTERNAL_SERVER_ERROR, "Ошибка: ", failure, "Ошибка при поиске игроков");
        }
    }

    @GetMapping("/debug/player-count")
    public ResponseEntity<Response> debugPlayerCount() {
        try {
            var counts = players.playerCounts();
            return ResponseEntity.ok(new PlayerCount(true, counts.total(), counts.active(), counts.confirmed()));
        } catch (StorageFailure failure) {
            return failure(HttpStatus.OK, "", failure, "Ошибка при подсчете игроков");
        }
    }

    @PostMapping("/create-test-player")
    public ResponseEntity<Response> createTestPlayer(@RequestBody PlayerInput player) {
        if (player.nombre() == null || player.email() == null) {
            return ResponseEntity.badRequest().body(new ErrorResponse(false, "Имя и email обязательны"));
        }
        try {
            var result = players.create(player);
            if (result.isEmpty()) {
                return ResponseEntity.badRequest().body(new ErrorResponse(false, "Игрок с таким email уже существует"));
            }
            var creation = result.orElseThrow();
            if (!creation.inserted()) {
                return ResponseEntity.ok(new ErrorResponse(false, "Не удалось создать игрока"));
            }
            // Старый ответ завершался ошибкой после успешной вставки, если в карточке не было этих полей.
            if (player.apellido() == null || player.telefono() == null) {
                return ResponseEntity.internalServerError().body(new CreationResponse(
                        false, "Ошибка: null", creation.id(), null));
            }
            return ResponseEntity.ok(new CreationResponse(true, "Игрок успешно создан", creation.id(), player));
        } catch (StorageFailure failure) {
            return failure(HttpStatus.INTERNAL_SERVER_ERROR, "Ошибка: ", failure, "Ошибка при создании игрока");
        }
    }

    @PostMapping("/create-test-players-bulk")
    public ResponseEntity<Response> createTestPlayersBulk(@RequestParam(defaultValue = "5") int count) {
        try {
            var created = players.createBatch(count).stream().map(CreatedPlayer::new).toList();
            return ResponseEntity.ok(new CreatedPlayers(true, created.size(), count, created,
                    "Создано игроков: %d из %d".formatted(created.size(), count)));
        } catch (StorageFailure failure) {
            return failure(HttpStatus.INTERNAL_SERVER_ERROR, "Ошибка: ", failure, "Ошибка при массовом создании игроков");
        }
    }

    @PostMapping("/delete-test-players-bulk")
    public ResponseEntity<Response> deleteTestPlayersBulk(@RequestParam(defaultValue = "5") int count) {
        List<TestPlayer> recent;
        try {
            recent = players.recentTestPlayers(count);
        } catch (StorageFailure failure) {
            return failure(HttpStatus.INTERNAL_SERVER_ERROR, "Ошибка поиска: ", failure,
                    "Ошибка при поиске тестовых игроков для удаления");
        }
        if (recent.isEmpty()) {
            return ResponseEntity.ok(new NoPlayersDeleted(true, 0, "Тестовые игроки не найдены"));
        }

        // Отмена должна пройти через обычную обработку резерва до удаления профилей.
        recent.forEach(player -> cancelRegistrations(player.id()));
        try {
            int deleted = players.deleteRecentTestPlayers(count);
            return ResponseEntity.ok(new DeletedPlayers(true, deleted, count, recent,
                    "Удалено игроков: %d из %d".formatted(deleted, count)));
        } catch (StorageFailure failure) {
            return failure(HttpStatus.INTERNAL_SERVER_ERROR, "Ошибка удаления: ", failure,
                    "Ошибка при удалении тестовых игроков");
        }
    }

    private void cancelRegistrations(long playerId) {
        try {
            registrations.cancelAllRegistrationsForPlayer(playerId);
        } catch (RuntimeException failure) {
            LOGGER.warn("Не удалось отменить регистрации для игрока {}", playerId, failure);
        }
    }

    @GetMapping("/test-players-count")
    public ResponseEntity<Response> getTestPlayersCount() {
        try {
            var counts = players.testPlayerCounts();
            return ResponseEntity.ok(new TestPlayerCount(true, counts.count(), counts.minId(), counts.maxId()));
        } catch (StorageFailure failure) {
            return failure(HttpStatus.OK, "", failure, "Ошибка при подсчете тестовых игроков");
        }
    }

    @GetMapping("/debug/first-players")
    public ResponseEntity<Response> getFirstPlayers() {
        try {
            return ResponseEntity.ok(new PlayersList<>(players.firstPlayers()));
        } catch (StorageFailure failure) {
            return failure(HttpStatus.OK, "", failure, "Ошибка получения первых игроков");
        }
    }

    @GetMapping("/available-pairs")
    public ResponseEntity<Response> getAvailablePairs(@RequestParam Long tournamentId) {
        if (tournaments.find(tournamentId).isEmpty()) {
            return ResponseEntity.badRequest().body(new ErrorResponse(false, "Турнир не найден"));
        }
        try {
            var pairs = pairsOf(players.availablePairMembers(tournamentId));
            return ResponseEntity.ok(new PairsList(true, pairs, pairs.size(), true));
        } catch (StorageFailure failure) {
            return failure(HttpStatus.INTERNAL_SERVER_ERROR, "Ошибка: ", failure, "Ошибка при получении списка пар");
        }
    }

    private List<Pair> pairsOf(List<Player> candidates) {
        var pairs = new ArrayList<Pair>();
        for (int first = 0; first < candidates.size(); first++) {
            for (int second = first + 1; second < candidates.size(); second++) {
                pairs.add(new Pair(candidates.get(first), candidates.get(second)));
            }
        }
        return pairs;
    }

    private ResponseEntity<Response> failure(HttpStatus status, String prefix, StorageFailure failure, String context) {
        LOGGER.error(context, failure);
        String message = prefix.isEmpty() ? failure.getMessage() : prefix + failure.getMessage();
        return ResponseEntity.status(status).body(new ErrorResponse(false, message));
    }

    public sealed interface Response permits ErrorResponse, PlayersWithMessage, PlayersList, PlayerCount,
            CreationResponse, CreatedPlayers, NoPlayersDeleted, DeletedPlayers, TestPlayerCount, PairsList {}

    record ErrorResponse(boolean success, String message) implements Response {}

    record PlayersWithMessage(boolean success, List<Player> players, int count, String message) implements Response {}

    record PlayersList<T>(boolean success, List<T> players, int count) implements Response {
        PlayersList(List<T> players) {
            this(true, players, players.size());
        }
    }

    record PlayerCount(boolean success, @JsonProperty("total_players") int total,
                       @JsonProperty("active_players") int active,
                       @JsonProperty("confirmed_players") int confirmed) implements Response {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CreationResponse(boolean success, String message, Long id, PlayerInput player) implements Response {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CreatedPlayer(Long id, String nombre, String apellido, String email) {
        CreatedPlayer(TestTournamentPlayers.CreatedPlayer player) {
            this(player.id(), player.nombre(), player.apellido(), player.email());
        }
    }

    record CreatedPlayers(boolean success, int created, int total, List<CreatedPlayer> players,
                          String message) implements Response {}

    record NoPlayersDeleted(boolean success, int deleted, String message) implements Response {}

    record DeletedPlayers(boolean success, int deleted, int requested, List<TestPlayer> players,
                          String message) implements Response {}

    record TestPlayerCount(boolean success, int count, int minId, int maxId) implements Response {}

    record PairsList(boolean success, List<Pair> pairs, int count, boolean isDoubles) implements Response {}

    record Pair(List<Long> playerIds, Player player1, Player player2, String displayName) {
        Pair(Player player1, Player player2) {
            this(List.of(player1.id(), player2.id()), player1, player2, player1.name() + " + " + player2.name());
        }
    }
}
