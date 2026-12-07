package com.padle.core.persistence.testtournament;

import com.padle.core.application.testtournament.TestTournamentPlayers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Slf4j
@Repository
@RequiredArgsConstructor
public class JdbcTestTournamentPlayers implements TestTournamentPlayers {

    private static final String ALL_PLAYERS = """
            SELECT p.id, p.nombre, p.apellido, p.email, p.telefono
            FROM player_padel_db p
            ORDER BY p.nombre, p.apellido
            """;
    private static final String PAIR_SELECTION = """
            SELECT p.id, p.nombre, p.apellido, p.email, p.telefono
            FROM player_padel_db p
            WHERE p.activo AND p.id NOT IN (
                SELECT player_id FROM tournament_registrations_db WHERE tournament_id = ? AND is_active
            )
            """;
    private static final String ORDER_PLAYERS = "ORDER BY p.nombre, p.apellido";
    private static final String SEARCH_PLAYERS = """
            SELECT id, nombre, apellido, email, telefono
            FROM player_padel_db
            WHERE activo = true AND email_confirmado = true
                AND (LOWER(nombre) LIKE LOWER(?) OR LOWER(apellido) LIKE LOWER(?) OR LOWER(email) LIKE LOWER(?))
            ORDER BY nombre, apellido
            LIMIT 20
            """;
    private static final String COUNT_PLAYERS = """
            SELECT COUNT(*) AS total,
                   SUM(CASE WHEN activo THEN 1 ELSE 0 END) AS activos,
                   SUM(CASE WHEN email_confirmado THEN 1 ELSE 0 END) AS confirmados
            FROM player_padel_db
            """;
    private static final String PLAYER_EXISTS = "SELECT COUNT(*) FROM player_padel_db WHERE email = ?";
    private static final String INSERT_PLAYER = """
            INSERT INTO player_padel_db
                (nombre, apellido, email, telefono, password_hash, activo, email_confirmado, fecha_registro)
            VALUES (?, ?, ?, ?, ?, true, true, NOW())
            """;
    private static final String MAX_TEST_PLAYER_NUMBER = """
            SELECT COALESCE(MAX(CAST(SUBSTRING(email FROM 'test\\.player(\\d+)@') AS INTEGER)), 0)
            FROM player_padel_db
            WHERE email LIKE 'test.player%@test.com'
            """;
    private static final String RECENT_TEST_PLAYERS = """
            SELECT id, email
            FROM player_padel_db
            WHERE email LIKE 'test.player%@test.com'
            ORDER BY id DESC LIMIT ?
            """;
    private static final String DELETE_TEST_PLAYERS = """
            DELETE FROM player_padel_db WHERE id IN (
                SELECT id
                FROM player_padel_db
                WHERE email LIKE 'test.player%@test.com'
                ORDER BY id DESC LIMIT ?
            )
            """;
    private static final String COUNT_TEST_PLAYERS = """
            SELECT COUNT(*) AS count, MIN(id) AS min_id, MAX(id) AS max_id
            FROM player_padel_db
            WHERE email LIKE 'test.player%@test.com'
            """;
    private static final String FIRST_PLAYERS = "SELECT id, nombre, apellido, email FROM player_padel_db LIMIT 5";

    private final DataSource dataSource;

    @Override
    public List<Player> allPlayers() {
        return query(ALL_PLAYERS, this::playerWithDefaultPhone);
    }

    @Override
    public List<Player> availablePlayersForPairs(long tournamentId) {
        return query(PAIR_SELECTION + ORDER_PLAYERS, this::playerWithDefaultPhone, tournamentId);
    }

    @Override
    public List<Player> availablePairMembers(long tournamentId) {
        return query(PAIR_SELECTION + "AND p.email_confirmado = true\n" + ORDER_PLAYERS, this::player, tournamentId);
    }

    @Override
    public List<Player> search(String query) {
        String pattern = "%" + query + "%";
        return query(SEARCH_PLAYERS, this::player, pattern, pattern, pattern);
    }

    @Override
    public PlayerCounts playerCounts() {
        return query(COUNT_PLAYERS, row -> new PlayerCounts(
                row.getInt("total"), row.getInt("activos"), row.getInt("confirmados"))).get(0);
    }

    @Override
    public Optional<Creation> create(PlayerInput player) {
        try (var connection = dataSource.getConnection()) {
            if (emailExists(connection, player.email())) {
                return Optional.empty();
            }
            return Optional.of(insertPlayer(connection, player, "$2a$10$dummyhash" + System.currentTimeMillis()));
        } catch (SQLException failure) {
            throw new StorageFailure(failure);
        }
    }

    @Override
    public List<CreatedPlayer> createBatch(int count) {
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement(MAX_TEST_PLAYER_NUMBER);
             var rows = statement.executeQuery()) {
            int start = rows.next() ? rows.getInt(1) + 1 : 1;
            var created = new ArrayList<CreatedPlayer>();
            for (int offset = 0; offset < count; offset++) {
                createNumberedPlayer(connection, start + offset).ifPresent(created::add);
            }
            return List.copyOf(created);
        } catch (SQLException failure) {
            throw new StorageFailure(failure);
        }
    }

    private Optional<CreatedPlayer> createNumberedPlayer(Connection connection, int number) throws SQLException {
        var email = "test.player" + number + "@test.com";
        if (emailExists(connection, email)) {
            return Optional.empty();
        }
        var player = new PlayerInput("Тест" + number, "Игроков", email,
                "+7 999 123-45-" + "%02d".formatted(number % 100));
        var passwordHash = "$2a$10$testhash" + System.currentTimeMillis() + number;
        try {
            var creation = insertPlayer(connection, player, passwordHash);
            return creation.inserted()
                    ? Optional.of(new CreatedPlayer(creation.id(), player.nombre(), player.apellido(), player.email()))
                    : Optional.empty();
        } catch (SQLException failure) {
            log.warn("Ошибка при создании игрока с номером {}", number, failure);
            return Optional.empty();
        }
    }

    @Override
    public List<TestPlayer> recentTestPlayers(int count) {
        return query(RECENT_TEST_PLAYERS, row -> new TestPlayer(row.getLong("id"), row.getString("email")), count);
    }

    @Override
    public int deleteRecentTestPlayers(int count) {
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement(DELETE_TEST_PLAYERS)) {
            statement.setInt(1, count);
            return statement.executeUpdate();
        } catch (SQLException failure) {
            throw new StorageFailure(failure);
        }
    }

    @Override
    public TestPlayerCounts testPlayerCounts() {
        return query(COUNT_TEST_PLAYERS, row -> new TestPlayerCounts(
                row.getInt("count"), row.getInt("min_id"), row.getInt("max_id"))).get(0);
    }

    @Override
    public List<PlayerNames> firstPlayers() {
        return query(FIRST_PLAYERS, row -> new PlayerNames(
                row.getLong("id"), row.getString("nombre"), row.getString("apellido"), row.getString("email")));
    }

    private boolean emailExists(Connection connection, String email) throws SQLException {
        try (var statement = connection.prepareStatement(PLAYER_EXISTS)) {
            statement.setString(1, email);
            try (var rows = statement.executeQuery()) {
                return rows.next() && rows.getInt(1) > 0;
            }
        }
    }

    private Creation insertPlayer(Connection connection, PlayerInput player, String passwordHash) throws SQLException {
        try (var statement = connection.prepareStatement(INSERT_PLAYER, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, player.nombre());
            statement.setString(2, player.apellido());
            statement.setString(3, player.email());
            statement.setString(4, player.telefono());
            statement.setString(5, passwordHash);
            if (statement.executeUpdate() == 0) {
                return new Creation(false, null);
            }
            try (var keys = statement.getGeneratedKeys()) {
                return new Creation(true, keys.next() ? keys.getLong(1) : null);
            }
        }
    }

    private Player playerWithDefaultPhone(ResultSet row) throws SQLException {
        return player(row, Objects.requireNonNullElse(row.getString("telefono"), ""));
    }

    private Player player(ResultSet row) throws SQLException {
        return player(row, row.getString("telefono"));
    }

    private Player player(ResultSet row, String phone) throws SQLException {
        String lastName = Optional.ofNullable(row.getString("apellido")).map(" "::concat).orElse("");
        return new Player(row.getLong("id"), row.getString("nombre") + lastName, row.getString("email"), phone);
    }

    private <T> List<T> query(String sql, ReadRow<T> readRow, Object... parameters) {
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < parameters.length; index++) {
                statement.setObject(index + 1, parameters[index]);
            }
            try (var rows = statement.executeQuery()) {
                var result = new ArrayList<T>();
                while (rows.next()) {
                    result.add(readRow.read(rows));
                }
                return List.copyOf(result);
            }
        } catch (SQLException failure) {
            throw new StorageFailure(failure);
        }
    }

    @FunctionalInterface
    private interface ReadRow<T> {
        T read(ResultSet row) throws SQLException;
    }
}
