package com.padle.core.persistence.testtournament;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import javax.sql.DataSource;

import com.padle.core.application.testtournament.TestTournamentRoster;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;

@Slf4j
@Repository
@RequiredArgsConstructor
public class JdbcTestTournamentRoster implements TestTournamentRoster {

    private static final String ACTIVE_COUNT = """
            SELECT COUNT(*) FROM tournament_registrations_db
            WHERE tournament_id = ? AND is_active
            """;

    private final DataSource dataSource;

    @Override
    public Overview overview(List<Long> tournamentIds) {
        var stats = new HashMap<Long, Stats>();
        int availablePlayers = 0;
        try (var connection = dataSource.getConnection()) {
            readStats(connection, tournamentIds, stats);
            try (var statement = connection.prepareStatement("""
                    SELECT COUNT(*) FROM player_padel_db WHERE activo = true AND email_confirmado = true
                    """);
                 var rows = statement.executeQuery()) {
                rows.next();
                availablePlayers = rows.getInt(1);
            }
        } catch (SQLException | RuntimeException failure) {
            log.error("Ошибка при получении статистики турниров", failure);
        }
        return new Overview(stats, availablePlayers);
    }

    @Override
    public Map<Long, Stats> stats(List<Long> tournamentIds) {
        var stats = new HashMap<Long, Stats>();
        try (var connection = dataSource.getConnection()) {
            readStats(connection, tournamentIds, stats);
            return stats;
        } catch (SQLException failure) {
            throw storageFailure(failure);
        }
    }

    private void readStats(Connection connection, List<Long> ids, Map<Long, Stats> result) throws SQLException {
        for (long id : ids) {
            result.put(id, stats(connection, id));
        }
    }

    static Stats stats(Connection connection, long id) throws SQLException {
        return findEvent(connection, id).map(event -> stats(connection, event)).orElseGet(Stats::empty);
    }

    private static Stats stats(Connection connection, Event event) {
        var totals = registrationTotals(connection, event);
        var confirmed = readCount(connection, event.id(), event.doubles() ? occupiedPairSql() : """
                SELECT COUNT(*) FROM tournament_registrations_db
                WHERE tournament_id = ? AND status NOT IN ('WAITLIST', 'CANCELLED') AND is_active
                """);
        var totalPlayers = event.doubles() ? readCount(connection, event.id(), ACTIVE_COUNT + """
                AND status IN ('CONFIRMED', 'PAIR_REGISTERED', 'PARTNER_INVITED')
                """) : OptionalInt.empty();
        Integer available = confirmed.isPresent() ? event.info().maxPlayers() - confirmed.getAsInt() : null;
        return new Stats(totals.registrations(), totals.waitlisted(), confirmed.isPresent() ? confirmed.getAsInt() : null,
                available, event.info().maxPlayers(), totalPlayers.isPresent() ? totalPlayers.getAsInt() : null);
    }

    private static String occupiedPairSql() {
        return "SELECT COUNT(DISTINCT " + TournamentRegistrationRepository.OCCUPIED_PAIR_KEY
                + ") FROM tournament_registrations_db WHERE tournament_id = ?"
                + TournamentRegistrationRepository.OCCUPIED_PAIR_FILTER;
    }

    private static Totals registrationTotals(Connection connection, Event event) {
        String sql = event.doubles() ? """
                SELECT COUNT(*), COUNT(DISTINCT main_player_id) FILTER
                    (WHERE status = 'WAITLIST' AND is_double_registration)
                FROM tournament_registrations_db WHERE tournament_id = ? AND is_active
                """ : """
                SELECT COUNT(*), COUNT(*) FILTER (WHERE status = 'WAITLIST')
                FROM tournament_registrations_db WHERE tournament_id = ? AND is_active
                """;
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, event.id());
            try (var rows = statement.executeQuery()) {
                rows.next();
                return new Totals(rows.getInt(1), rows.getInt(2));
            }
        } catch (SQLException failure) {
            log.error("Ошибка при получении общего количества регистраций", failure);
            return new Totals(null, null);
        }
    }

    private static OptionalInt readCount(Connection connection, long id, String sql) {
        try {
            return OptionalInt.of(queryCount(connection, id, sql));
        } catch (SQLException failure) {
            log.error("Ошибка при подсчёте регистраций турнира {}", id, failure);
            return OptionalInt.empty();
        }
    }

    private static int queryCount(Connection connection, long id, String sql) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, id);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    @Override
    public EnhancedStats enhancedStats(long tournamentId) {
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement("""
                     SELECT COUNT(DISTINCT position), COUNT(*),
                            COUNT(*) FILTER (WHERE status = 'CONFIRMED'),
                            COUNT(DISTINCT position) FILTER (WHERE status = 'CONFIRMED')
                     FROM tournament_registrations_db WHERE tournament_id = ?
                     """)) {
            statement.setLong(1, tournamentId);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return new EnhancedStats(rows.getInt(1), rows.getInt(2), rows.getInt(3), rows.getInt(4));
            }
        } catch (SQLException failure) {
            throw storageFailure(failure);
        }
    }

    @Override
    public Optional<NumberedBatch> registerNumbered(long tournamentId, int count, int startId) {
        try (var connection = dataSource.getConnection()) {
            var event = findEvent(connection, tournamentId);
            if (event.isEmpty()) {
                return Optional.empty();
            }
            var current = event.orElseThrow();
            var info = current.info();
            Objects.requireNonNull(info.category());
            var batch = new BatchProgress();
            for (int playerId = startId; playerId < startId + count; playerId++) {
                try {
                    registerPlayer(connection, tournamentId, playerId, batch);
                } catch (RuntimeException failure) {
                    batch.failures.add(new Failed(playerId, failure, false));
                }
            }
            return Optional.of(new NumberedBatch(info, batch.finish(stats(connection, current))));
        } catch (SQLException failure) {
            throw storageFailure(failure);
        }
    }

    @Override
    public Optional<Batch> registerSelected(long tournamentId, List<Long> playerIds) {
        try (var connection = dataSource.getConnection()) {
            var event = findEvent(connection, tournamentId);
            if (event.isEmpty()) {
                return Optional.empty();
            }
            var current = event.orElseThrow();
            var batch = selectPlayers(connection, current, playerIds);
            return Optional.of(batch.finish(stats(connection, current)));
        } catch (SQLException failure) {
            throw storageFailure(failure);
        }
    }

    private BatchProgress selectPlayers(Connection connection, Event event, List<Long> ids) throws SQLException {
        var batch = new BatchProgress();
        int confirmed = Objects.requireNonNullElse(stats(connection, event).confirmed(), 0);
        int nextWaitlistPosition = queryCount(connection, event.id(), """
                SELECT COALESCE(MAX(waitlist_position), 0)
                FROM tournament_registrations_db WHERE tournament_id = ? AND waitlist_position IS NOT NULL
                """) + 1;
        for (long playerId : ids) {
            try {
                if (alreadyRegistered(connection, event.id(), playerId)) {
                    batch.alreadyRegistered++;
                } else if (confirmed + batch.registered.size() < event.info().maxPlayers()) {
                    registerPlayer(connection, event.id(), playerId, batch);
                } else {
                    addToWaitlist(connection, event.id(), playerId, nextWaitlistPosition++, batch);
                }
            } catch (SQLException failure) {
                batch.failures.add(new Failed(playerId, storageFailure(failure), true));
            } catch (RuntimeException failure) {
                batch.failures.add(new Failed(playerId, failure, true));
            }
        }
        return batch;
    }

    private boolean alreadyRegistered(Connection connection, long tournamentId, long playerId) throws SQLException {
        try (var statement = connection.prepareStatement("""
                SELECT 1 FROM tournament_registrations_db WHERE tournament_id = ? AND player_id = ? AND is_active
                """)) {
            statement.setLong(1, tournamentId);
            statement.setLong(2, playerId);
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private void registerPlayer(Connection connection, long tournamentId, long playerId, BatchProgress batch) {
        try {
            int position = TestRegistrationWrites.nextRegistrationPosition(connection, tournamentId);
            var now = LocalDateTime.now();
            TestRegistrationWrites.saveRegistration(connection, tournamentId, playerId, null, null, null,
                    now, position, "CONFIRMED", null);
            batch.registered.add(new Registered(playerId, position, now.toString()));
        } catch (TestRegistrationWrites.AlreadyRegistered conflict) {
            batch.alreadyRegistered++;
        } catch (SQLException failure) {
            batch.failures.add(new Failed(playerId, storageFailure(failure), true));
        }
    }

    private void addToWaitlist(Connection connection, long tournamentId, long playerId,
                               int position, BatchProgress batch) {
        try {
            var now = LocalDateTime.now();
            TestRegistrationWrites.saveRegistration(connection, tournamentId, playerId, null, null, null,
                    now, null, "WAITLIST", position);
            batch.waitlisted.add(new Waitlisted(playerId, position, now.toString()));
        } catch (TestRegistrationWrites.AlreadyRegistered conflict) {
            log.debug("Игрок {} уже зарегистрирован в турнире {}", playerId, tournamentId);
        } catch (SQLException failure) {
            // Исторически ошибка отдельной вставки в резерв не включается в сводку.
            log.error("Ошибка при добавлении игрока в резерв: tournamentId={}, type={}, sqlState={}",
                    tournamentId, failure.getClass().getSimpleName(), failure.getSQLState());
        }
    }

    @Override
    public Cleared clear(long tournamentId, int maxPlayerId) {
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement("""
                     DELETE FROM tournament_registrations_db WHERE tournament_id = ? AND player_id <= ?
                     """)) {
            statement.setLong(1, tournamentId);
            statement.setInt(2, maxPlayerId);
            int deleted = statement.executeUpdate();
            return new Cleared(deleted, stats(connection, tournamentId));
        } catch (SQLException failure) {
            throw storageFailure(failure);
        }
    }

    private static Optional<Event> findEvent(Connection connection, long id) throws SQLException {
        try (var statement = connection.prepareStatement("""
                SELECT nombre, categoria_nivel, cupo_max, modalidad FROM tournaments_db WHERE id = ?
                """)) {
            statement.setLong(1, id);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? Optional.of(event(rows, id)) : Optional.empty();
            }
        }
    }

    private static Event event(ResultSet row, long id) throws SQLException {
        var info = new TournamentInfo(id, row.getString("nombre"), row.getString("categoria_nivel"),
                row.getInt("cupo_max"));
        return new Event(id, "DOBLES".equals(row.getString("modalidad")), info);
    }

    private static StorageFailure storageFailure(SQLException failure) {
        return new StorageFailure(failure, failure.getSQLState());
    }

    private record Event(long id, boolean doubles, TournamentInfo info) {}

    private record Totals(@Nullable Integer registrations, @Nullable Integer waitlisted) {}

    private static final class BatchProgress {
        private int alreadyRegistered;
        private final List<Registered> registered = new ArrayList<>();
        private final List<Waitlisted> waitlisted = new ArrayList<>();
        private final List<Failed> failures = new ArrayList<>();

        private Batch finish(Stats stats) {
            return new Batch(alreadyRegistered, List.copyOf(registered), List.copyOf(waitlisted),
                    List.copyOf(failures), stats);
        }
    }
}
