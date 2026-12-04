package com.padle.core.application.testtournament;

import java.util.List;
import java.util.Optional;

public interface TestTournamentPlayers {
    List<Player> allPlayers();

    List<Player> availablePlayersForPairs(long tournamentId);

    List<Player> availablePairMembers(long tournamentId);

    List<Player> search(String query);

    PlayerCounts playerCounts();

    Optional<Creation> create(PlayerInput player);

    List<CreatedPlayer> createBatch(int count);

    List<TestPlayer> recentTestPlayers(int count);

    int deleteRecentTestPlayers(int count);

    TestPlayerCounts testPlayerCounts();

    List<PlayerNames> firstPlayers();

    record Player(long id, String name, String email, String phone) {}

    record PlayerCounts(int total, int active, int confirmed) {}

    record PlayerInput(String nombre, String apellido, String email, String telefono) {}

    record Creation(boolean inserted, Long id) {}

    record CreatedPlayer(Long id, String nombre, String apellido, String email) {}

    record TestPlayer(long id, String email) {}

    record TestPlayerCounts(int count, int minId, int maxId) {}

    record PlayerNames(long id, String nombre, String apellido, String email) {}

    final class StorageFailure extends RuntimeException {
        public StorageFailure(Throwable cause) {
            super(cause.getMessage(), cause);
        }
    }
}
