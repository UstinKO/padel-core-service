package com.padle.core.persistence.testtournament;

import com.padle.core.application.testtournament.ManualTournamentRegistration;
import com.padle.core.persistence.tournament.JdbcCanchaBookingStore;
import com.padle.core.persistence.testtournament.TestRegistrationWrites.AlreadyRegistered;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static com.padle.core.persistence.testtournament.TestRegistrationWrites.nextRegistrationPosition;
import static com.padle.core.persistence.testtournament.TestRegistrationWrites.saveRegistration;

@Repository
@RequiredArgsConstructor
public class JdbcManualTournamentRegistration implements ManualTournamentRegistration {
    private final DataSource dataSource;

    @Override
    public Result register(long tournamentId, List<Player> players, @Nullable UUID requestKey,
                           Supplier<String> guestPasswordHash) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                var result = registerInTransaction(conn, tournamentId, players, requestKey, guestPasswordHash);
                conn.commit();
                return result;
            } catch (SQLException | RuntimeException failure) {
                conn.rollback();
                throw failure;
            }
        } catch (ManualRegistrationRejected rejected) {
            return new Rejected(rejected.reason);
        } catch (AlreadyRegistered rejected) {
            return new Rejected(Reason.ALREADY_REGISTERED);
        } catch (SQLException | RuntimeException failure) {
            return new Failed(failure, failure instanceof SQLException sql ? sql.getSQLState() : null);
        }
    }

    private Registered registerInTransaction(Connection conn, long tournamentId, List<Player> players,
                                             @Nullable UUID requestKey, Supplier<String> guestPasswordHash)
            throws SQLException {
        boolean doubles = players.size() == 2;
        int capacity = lockRegistrationTournament(conn, tournamentId, doubles);
        var request = requestKey == null ? null : new IdempotentRequest(requestKey, registrationFingerprint(players));
        if (request != null) {
            var previous = previousManualRegistration(conn, tournamentId, request);
            if (previous.isPresent()) {
                return previous.orElseThrow();
            }
        }
        lockManualPhones(conn, players);
        List<Long> ids = resolvePlayers(conn, players, guestPasswordHash);
        if (doubles && ids.get(0).equals(ids.get(1))) {
            throw new ManualRegistrationRejected(Reason.SAME_PLAYER);
        }
        var result = saveManualRegistration(conn, tournamentId, ids, capacity);
        if (request != null) {
            saveManualRequest(conn, tournamentId, request, ids);
        }
        return result;
    }

    private List<Long> resolvePlayers(Connection conn, List<Player> players, Supplier<String> guestPasswordHash)
            throws SQLException {
        List<Long> ids = new ArrayList<>(players.size());
        for (Player player : players) {
            ids.add(resolveOrCreateGuestPlayer(conn, player, guestPasswordHash));
        }
        return List.copyOf(ids);
    }

    private int lockRegistrationTournament(Connection conn, long tournamentId, boolean doubles) throws SQLException {
        try (PreparedStatement statement = conn.prepareStatement(
                "SELECT modalidad, cupo_max FROM tournaments_db WHERE id = ? FOR UPDATE")) {
            statement.setLong(1, tournamentId);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new ManualRegistrationRejected(Reason.TOURNAMENT_MISSING);
                }
                if (doubles != "DOBLES".equals(row.getString("modalidad"))) {
                    throw new ManualRegistrationRejected(doubles ? Reason.REQUIRES_DOUBLES : Reason.REQUIRES_SINGLES);
                }
                return row.getInt("cupo_max");
            }
        }
    }

    private Registered saveManualRegistration(Connection conn, long tournamentId, List<Long> ids,
                                              int capacity) throws SQLException {
        var stats = JdbcTestTournamentRoster.stats(conn, tournamentId);
        var existingPosition = activeRegistrationPosition(conn, tournamentId, ids);
        if (existingPosition.isPresent()) {
            return new Registered(tournamentId, ids, existingPosition.orElseThrow(), stats);
        }
        if (stats.confirmed() >= capacity) {
            throw new ManualRegistrationRejected(Reason.FULL);
        }
        boolean doubles = ids.size() == 2;
        if (doubles) {
            requirePreviousPairInactive(conn, tournamentId, ids);
        }
        int position = nextRegistrationPosition(conn, tournamentId);
        LocalDateTime bookedAt = LocalDateTime.now();
        UUID bookingId = doubles ? UUID.randomUUID() : null;
        for (int i = 0; i < ids.size(); i++) {
            saveRegistration(conn, tournamentId, ids.get(i), doubles ? ids.get(1 - i) : null,
                    doubles ? ids.get(0) : null, bookingId, bookedAt, position, "CONFIRMED", null);
        }
        JdbcCanchaBookingStore.recordManual(conn, tournamentId, ids);
        return new Registered(tournamentId, ids, position, JdbcTestTournamentRoster.stats(conn, tournamentId));
    }

    private void requirePreviousPairInactive(Connection conn, long tournamentId, List<Long> ids) throws SQLException {
        try (PreparedStatement statement = conn.prepareStatement("""
                SELECT 1 FROM tournament_registrations_db prior JOIN tournament_registrations_db remaining
                    ON remaining.tournament_id = prior.tournament_id AND remaining.player_id <> prior.player_id
                   AND remaining.is_active AND remaining.is_double_registration
                   AND (remaining.pair_booking_id = prior.pair_booking_id
                     OR (remaining.pair_booking_id IS NULL AND prior.pair_booking_id IS NULL
                       AND remaining.main_player_id = prior.main_player_id))
                WHERE prior.tournament_id = ? AND prior.player_id IN (?, ?) AND NOT prior.is_active
                LIMIT 1
                """)) {
            statement.setLong(1, tournamentId);
            statement.setLong(2, ids.get(0));
            statement.setLong(3, ids.get(1));
            try (ResultSet row = statement.executeQuery()) {
                if (row.next()) {
                    throw new ManualRegistrationRejected(Reason.PREVIOUS_PAIR_ACTIVE);
                }
            }
        }
    }

    private String registrationFingerprint(List<Player> players) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (Player player : players) {
                for (Object field : new Object[]{player.id(), player.nombre(), player.apellido(), player.telefono()}) {
                    byte[] bytes = Objects.toString(field, "").getBytes(StandardCharsets.UTF_8);
                    digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(field == null ? -1 : bytes.length).array());
                    digest.update(bytes);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private Optional<Registered> previousManualRegistration(Connection conn, long tournamentId,
                                                           IdempotentRequest request) throws SQLException {
        try (PreparedStatement statement = conn.prepareStatement("""
                SELECT req.fingerprint, req.first_player_id, req.second_player_id,
                       first.is_active AND first.cancellation_version = req.first_version
                         AND (req.second_player_id IS NULL OR
                              second.is_active AND second.cancellation_version = req.second_version) AS current
                FROM admin_registration_requests_db req
                LEFT JOIN tournament_registrations_db first
                  ON first.tournament_id = req.tournament_id AND first.player_id = req.first_player_id
                LEFT JOIN tournament_registrations_db second
                  ON second.tournament_id = req.tournament_id AND second.player_id = req.second_player_id
                WHERE req.tournament_id = ? AND req.request_key = ?
                """)) {
            statement.setLong(1, tournamentId);
            statement.setObject(2, request.key());
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    return Optional.empty();
                }
                if (!row.getBoolean("current") || !request.fingerprint().equals(row.getString("fingerprint"))) {
                    throw new ManualRegistrationRejected(Reason.REQUEST_CONFLICT);
                }
                long first = row.getLong("first_player_id");
                Long second = row.getObject("second_player_id", Long.class);
                var ids = second == null ? List.of(first) : List.of(first, second);
                int position = activeRegistrationPosition(conn, tournamentId, ids)
                        .orElseThrow(() -> new ManualRegistrationRejected(Reason.REQUEST_CONFLICT));
                return Optional.of(new Registered(tournamentId, ids, position,
                        JdbcTestTournamentRoster.stats(conn, tournamentId)));
            }
        }
    }

    private void saveManualRequest(Connection conn, long tournamentId, IdempotentRequest request, List<Long> ids)
            throws SQLException {
        try (PreparedStatement statement = conn.prepareStatement("""
                INSERT INTO admin_registration_requests_db
                    (tournament_id, request_key, fingerprint, first_player_id, second_player_id, first_version, second_version)
                SELECT first.tournament_id, ?, ?, first.player_id, second.player_id,
                       first.cancellation_version, second.cancellation_version
                FROM tournament_registrations_db first LEFT JOIN tournament_registrations_db second
                  ON second.tournament_id = first.tournament_id AND second.player_id = ?
                WHERE first.tournament_id = ? AND first.player_id = ?
                """)) {
            statement.setObject(1, request.key());
            statement.setString(2, request.fingerprint());
            statement.setObject(3, ids.size() == 2 ? ids.get(1) : null);
            statement.setLong(4, tournamentId);
            statement.setLong(5, ids.get(0));
            statement.executeUpdate();
        }
    }

    private Optional<Integer> activeRegistrationPosition(Connection conn, long tournamentId, List<Long> ids)
            throws SQLException {
        try (PreparedStatement statement = conn.prepareStatement("""
                SELECT position, partner_id, is_double_registration, pair_booking_id, player_id, status
                FROM tournament_registrations_db
                WHERE tournament_id = ? AND is_active AND player_id IN (?, ?)
                """)) {
            statement.setLong(1, tournamentId);
            statement.setLong(2, ids.get(0));
            statement.setLong(3, ids.get(ids.size() - 1));
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                int position = rows.getInt("position");
                if (ids.size() == 1 && !rows.getBoolean("is_double_registration")
                        && "CONFIRMED".equals(rows.getString("status"))) {
                    return Optional.of(position);
                }
                if (ids.size() == 2 && matchesActivePair(rows, ids)) {
                    return Optional.of(position);
                }
                throw new ManualRegistrationRejected(Reason.ALREADY_REGISTERED);
            }
        }
    }

    private boolean matchesActivePair(ResultSet rows, List<Long> ids) throws SQLException {
        UUID booking = rows.getObject("pair_booking_id", UUID.class);
        long player = rows.getLong("player_id");
        long partner = rows.getLong("partner_id");
        return booking != null && player != partner && ids.contains(player) && ids.contains(partner)
                && rows.getBoolean("is_double_registration") && "CONFIRMED".equals(rows.getString("status"))
                && rows.next() && booking.equals(rows.getObject("pair_booking_id", UUID.class))
                && rows.getLong("player_id") == partner && rows.getLong("partner_id") == player
                && rows.getBoolean("is_double_registration") && "CONFIRMED".equals(rows.getString("status"));
    }

    private long resolveOrCreateGuestPlayer(Connection conn, Player player, Supplier<String> guestPasswordHash)
            throws SQLException {
        if (player.id() != null) {
            return findActivePlayerId(conn, player.id());
        }
        if (player.nombre() == null || player.nombre().isBlank()) {
            throw new ManualRegistrationRejected(Reason.NAME_REQUIRED);
        }
        String phone = Objects.requireNonNullElse(player.telefono(), "").strip();
        var byPhone = findGuestByPhone(conn, phone);
        if (byPhone.isPresent()) {
            return byPhone.orElseThrow();
        }
        return createGuestPlayer(conn, player, phone, guestPasswordHash);
    }

    private long findActivePlayerId(Connection conn, long playerId) throws SQLException {
        try (PreparedStatement statement = conn.prepareStatement(
                "SELECT id FROM player_padel_db WHERE id = ? AND activo")) {
            statement.setLong(1, playerId);
            try (ResultSet row = statement.executeQuery()) {
                if (row.next()) {
                    return row.getLong(1);
                }
            }
        }
        throw new ManualRegistrationRejected(Reason.PLAYER_MISSING);
    }

    private long createGuestPlayer(Connection conn, Player player, String phone, Supplier<String> guestPasswordHash)
            throws SQLException {
        String email = "guest." + UUID.randomUUID() + "@1padel.guest";
        try (PreparedStatement statement = conn.prepareStatement("""
                INSERT INTO player_padel_db (nombre, apellido, email, telefono, password_hash,
                    activo, email_confirmado, fecha_registro, playing_side)
                VALUES (?, ?, ?, NULLIF(?, ''), ?, true, true, NOW(), ?)
                RETURNING id
                """)) {
            statement.setString(1, player.nombre().strip());
            statement.setString(2, Objects.requireNonNullElse(player.apellido(), "").strip());
            statement.setString(3, email);
            statement.setString(4, phone);
            statement.setString(5, guestPasswordHash.get());
            statement.setString(6, player.playingSide() == null ? null : player.playingSide().name());
            try (ResultSet row = statement.executeQuery()) {
                if (row.next()) {
                    return row.getLong(1);
                }
            }
        }
        throw new SQLException("Вставка гостевого профиля не вернула ID");
    }

    private String phoneKey(String phone) {
        String digits = Objects.requireNonNullElse(phone, "").replaceAll("[^0-9]", "");
        return digits.substring(Math.max(0, digits.length() - 10));
    }

    private void lockManualPhones(Connection conn, List<Player> players) throws SQLException {
        var keys = players.stream().filter(player -> player.id() == null)
                .map(player -> phoneKey(player.telefono())).filter(key -> !key.isEmpty()).distinct().sorted().toList();
        try (PreparedStatement lock = conn.prepareStatement("SELECT pg_advisory_xact_lock(hashtext(?))")) {
            for (String key : keys) {
                lock.setString(1, "partner-phone:" + key);
                lock.execute();
            }
        }
    }

    private Optional<Long> findGuestByPhone(Connection conn, String phone) throws SQLException {
        String phoneKey = phoneKey(phone);
        if (phoneKey.isEmpty()) {
            return Optional.empty();
        }
        try (PreparedStatement statement = conn.prepareStatement("""
                SELECT id, activo FROM player_padel_db WHERE telefono IS NOT NULL
                AND RIGHT(regexp_replace(telefono, '[^0-9]', '', 'g'), 10) = ?
                """)) {
            statement.setString(1, phoneKey);
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    return Optional.empty();
                }
                long id = row.getLong("id");
                if (!row.getBoolean("activo") || row.next()) {
                    throw new ManualRegistrationRejected(Reason.AMBIGUOUS_PHONE);
                }
                return Optional.of(id);
            }
        }
    }

    private record IdempotentRequest(UUID key, String fingerprint) {}

    private static final class ManualRegistrationRejected extends RuntimeException {
        private final Reason reason;

        private ManualRegistrationRejected(Reason reason) {
            this.reason = reason;
        }
    }
}
