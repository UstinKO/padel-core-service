package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.CanchaBookingPricing.Action;
import com.padle.core.application.registration.CanchaBookingPricing;
import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Configuration;
import com.padle.core.application.registration.CanchaBookingPricing.Offer;
import com.padle.core.application.registration.CanchaBookingPricing.Price;
import com.padle.core.application.registration.CanchaBookingPricing.Tariff;
import com.padle.core.application.registration.CanchaBookingStore;
import com.padle.core.application.registration.RegistrationStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class JdbcCanchaBookingStore implements CanchaBookingStore {
    private final NamedParameterJdbcTemplate jdbc;

    /** Ручной JDBC-сценарий владеет своей транзакцией; все записи используют именно его соединение. */
    public static void recordManual(Connection connection, long eventId, List<Long> playerIds) throws SQLException {
        if (connection.getAutoCommit()) {
            throw new IllegalStateException("История должна сохраняться вместе с ручной регистрацией");
        }
        var template = new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true));
        var store = new JdbcCanchaBookingStore(template);
        var now = Instant.now();
        var cycles = template.query("""
                SELECT r.id,r.cancellation_version,r.player_id,r.status,t.precio,t.moneda,t.duration_minutes,
                  (t.fecha_inicio + t.hora_inicio) AT TIME ZONE t.time_zone AS starts_at
                FROM tournament_registrations_db r JOIN tournaments_db t ON t.id=r.tournament_id
                WHERE t.id=:event AND t.tipo='CANCHA_ABIERTA' AND t.modalidad<>'DOBLES'
                  AND r.is_active AND r.player_id IN (:players)
                """, Map.of("event", eventId, "players", playerIds), (rs, index) -> {
            var price = CanchaBookingPricing.standard(rs.getBigDecimal("precio"),
                    rs.getString("moneda"), rs.getInt("duration_minutes"));
            return new Cycle(rs.getLong("id"), rs.getLong("cancellation_version"), eventId, rs.getLong("player_id"),
                    now, rs.getTimestamp("starts_at").toInstant(), Channel.ORGANIZER,
                    RegistrationStatus.valueOf(rs.getString("status")), price, now, null);
        });
        cycles.forEach(cycle -> store.insertCycle(cycle, Action.REGISTERED, now));
    }

    @Override
    public Optional<Configuration> configuration(long eventId) {
        return readConfiguration(eventId, true);
    }

    @Override
    public Optional<Configuration> settings(long eventId) {
        return readConfiguration(eventId, false);
    }

    private Optional<Configuration> readConfiguration(long eventId, boolean publishedOnly) {
        return jdbc.query("""
                SELECT * FROM cancha_booking_configurations WHERE event_id = :event
                  AND (NOT :publishedOnly OR published) ORDER BY revision DESC LIMIT 1
                """, Map.of("event", eventId, "publishedOnly", publishedOnly),
                (rs, row) -> configuration(rs, eventId)).stream().findFirst();
    }

    @Override
    public Optional<Configuration> configuration(long eventId, long playerId, Channel channel) {
        if (channel != Channel.TELEGRAM || playerId <= 0) return configuration(eventId);
        return jdbc.query("""
                SELECT c.* FROM cancha_booking_configurations c
                JOIN cancha_booking_pilot_publications p ON p.event_id=c.event_id AND p.revision=c.revision
                WHERE p.event_id=:event AND p.player_id=:player ORDER BY p.revision DESC LIMIT 1
                """, Map.of("event", eventId, "player", playerId), (rs, row) -> configuration(rs, eventId))
                .stream().findFirst().map(pilot -> configuration(eventId)
                        .filter(global -> global.revision() >= pilot.revision()).orElse(pilot))
                .or(() -> configuration(eventId));
    }

    private Configuration configuration(ResultSet rs, long eventId) throws SQLException {
        long revision = rs.getLong("revision");
        var tariffs = jdbc.query("""
                SELECT * FROM cancha_booking_tariffs WHERE event_id = :event AND revision = :revision ORDER BY code
                """, Map.of("event", eventId, "revision", revision), (tariff, index) -> new Tariff(
                tariff.getString("code"), tariff.getInt("duration_minutes"), tariff.getBigDecimal("amount"),
                tariff.getString("currency"), tariff.getBoolean("active")));
        Set<Channel> channels = csv(rs.getString("channels")).stream().map(Channel::valueOf).collect(Collectors.toSet());
        return new Configuration(revision, tariffs, new Offer(rs.getBoolean("enabled"), rs.getBigDecimal("percentage"),
                rs.getObject("hours_before", Integer.class), instant(rs, "ends_at"), channels,
                csv(rs.getString("tariff_codes"))));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publishPilot(long eventId, long expectedRevision, long playerId, long actorId, Instant at) {
        var event = jdbc.queryForList("""
                SELECT id FROM tournaments_db WHERE id=:event AND tipo='CANCHA_ABIERTA'
                  AND modalidad<>'DOBLES' FOR UPDATE
                """, Map.of("event", eventId), Long.class);
        if (event.isEmpty() || playerId <= 0 || actorId <= 0 || expectedRevision <= 0) {
            throw new IllegalArgumentException("Некорректная персональная публикация");
        }
        if (settings(eventId).map(Configuration::revision).orElse(0L) != expectedRevision) {
            throw new IllegalStateException("Версия настроек изменилась");
        }
        jdbc.update("""
                INSERT INTO cancha_booking_pilot_publications(event_id,player_id,revision,actor_id,published_at)
                VALUES (:event,:player,:revision,:actor,:at) ON CONFLICT DO NOTHING
                """, new MapSqlParameterSource().addValue("event", eventId).addValue("player", playerId)
                .addValue("revision", expectedRevision).addValue("actor", actorId).addValue("at", timestamp(at)));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void configure(long eventId, long expectedRevision, Configuration configuration, long actorId, Instant at) {
        saveConfiguration(eventId, expectedRevision, configuration, actorId, at, true);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void saveDraft(long eventId, long expectedRevision, Configuration configuration, long actorId, Instant at) {
        saveConfiguration(eventId, expectedRevision, configuration, actorId, at, false);
    }

    private void saveConfiguration(long eventId, long expectedRevision, Configuration configuration,
                                   long actorId, Instant at, boolean published) {
        var allowed = jdbc.queryForList("""
                SELECT id FROM tournaments_db WHERE id = :event AND tipo = 'CANCHA_ABIERTA'
                  AND modalidad <> 'DOBLES' FOR UPDATE
                """, Map.of("event", eventId), Long.class);
        if (allowed.isEmpty() || actorId <= 0) {
            throw new IllegalArgumentException("Настройка доступна для одиночной Cancha Abierta");
        }
        var previous = settings(eventId);
        if (previous.map(Configuration::revision).orElse(0L) != expectedRevision
                || configuration.revision() != expectedRevision + 1) {
            throw new IllegalStateException("Версия настроек изменилась");
        }
        var codes = configuration.tariffs().stream().map(Tariff::code).toList();
        if (previous.stream().flatMap(row -> row.tariffs().stream()).map(Tariff::code).anyMatch(code -> !codes.contains(code))) {
            throw new IllegalArgumentException("Использованный тариф можно отключить, но нельзя удалять");
        }
        insertConfiguration(eventId, configuration, actorId, at, published);
        configuration.tariffs().forEach(tariff -> jdbc.update("""
                INSERT INTO cancha_booking_tariffs(event_id,revision,code,duration_minutes,amount,currency,active)
                VALUES (:event,:revision,:code,:duration,:amount,:currency,:active)
                """, new MapSqlParameterSource().addValue("event", eventId).addValue("revision", configuration.revision())
                .addValue("code", tariff.code()).addValue("duration", tariff.durationMinutes()).addValue("amount", tariff.amount())
                .addValue("currency", tariff.currency()).addValue("active", tariff.active())));
    }

    private void insertConfiguration(long eventId, Configuration configuration, long actorId, Instant at, boolean published) {
        var offer = configuration.offer();
        jdbc.update("""
                INSERT INTO cancha_booking_configurations
                  (event_id,revision,enabled,percentage,hours_before,ends_at,channels,tariff_codes,actor_id,created_at,published)
                VALUES (:event,:revision,:enabled,:percentage,:hours,:ends,:channels,:codes,:actor,:at,:published)
                """, new MapSqlParameterSource().addValue("event", eventId).addValue("revision", configuration.revision())
                .addValue("enabled", offer.enabled()).addValue("percentage", offer.percentage())
                .addValue("hours", offer.hoursBefore()).addValue("ends", timestamp(offer.endsAt()))
                .addValue("channels", offer.channels().stream().map(Enum::name).sorted().collect(Collectors.joining(",")))
                .addValue("codes", offer.tariffCodes().stream().sorted().collect(Collectors.joining(",")))
                .addValue("actor", actorId).addValue("at", timestamp(at)).addValue("published", published));
    }

    @Override
    public Optional<Cycle> cycle(long registrationId, long version) {
        return jdbc.query("""
                SELECT * FROM cancha_booking_cycles WHERE registration_id = :id AND registration_version = :version
                """, key(registrationId, version), (rs, index) -> cycle(rs)).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void create(Cycle cycle, Action action, Instant at) {
        insertCycle(cycle, action, at);
    }

    private void insertCycle(Cycle cycle, Action action, Instant at) {
        if (action != Action.REGISTERED && action != Action.OBSERVED) {
            throw new IllegalArgumentException("Некорректное начало истории");
        }
        if (action == Action.REGISTERED && cycle.registeredAt() == null
                || action == Action.OBSERVED && (cycle.registeredAt() != null || cycle.channel() != Channel.UNKNOWN)) {
            throw new IllegalArgumentException("История не должна приписывать старой записи неизвестное время или канал");
        }
        var parameters = price(key(cycle.registrationId(), cycle.version()), cycle.price())
                .addValue("event", cycle.eventId()).addValue("player", cycle.playerId())
                .addValue("registered", timestamp(cycle.registeredAt())).addValue("starts", timestamp(cycle.startsAt()))
                .addValue("channel", cycle.channel().name()).addValue("status", cycle.status().name())
                .addValue("fixed", timestamp(cycle.fixedAt()));
        jdbc.update("""
                INSERT INTO cancha_booking_cycles
                  (registration_id,registration_version,event_id,player_id,registered_at,starts_at,channel,status,
                   tariff_code,duration_minutes,standard_amount,currency,discount_percentage,discount_amount,
                   final_amount,configuration_revision,early_booking,offer_deadline,fixed_at)
                VALUES (:id,:version,:event,:player,:registered,:starts,:channel,:status,:code,:duration,:standard,
                  :currency,:percentage,:discount,:total,:revision,:early,:deadline,:fixed)
                """, parameters);
        append(cycle.registrationId(), cycle.version(), action, at, null);
        if (cycle.fixedAt() != null) {
            append(cycle.registrationId(), cycle.version(), Action.PRICE_FIXED, cycle.fixedAt(), null);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void place(long registrationId, long version, RegistrationStatus status, Action action, Instant at) {
        if (action != Action.PROMOTED && action != Action.MOVED_TO_RESERVE) {
            throw new IllegalArgumentException("Некорректное изменение состава");
        }
        var parameters = key(registrationId, version).addValue("status", status.name());
        int changed = jdbc.update("""
                UPDATE cancha_booking_cycles SET status = :status
                WHERE registration_id = :id AND registration_version = :version
                  AND cancelled_at IS NULL AND status <> :status
                """, parameters);
        if (changed == 1) {
            append(registrationId, version, action, at, null);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void fix(long registrationId, long version, Price price, Instant at) {
        var parameters = price(key(registrationId, version), price).addValue("at", timestamp(at));
        int changed = jdbc.update("""
                UPDATE cancha_booking_cycles SET tariff_code=:code,duration_minutes=:duration,
                  standard_amount=:standard,currency=:currency,discount_percentage=:percentage,
                  discount_amount=:discount,final_amount=:total,configuration_revision=:revision,
                  early_booking=:early,offer_deadline=:deadline,fixed_at=:at
                WHERE registration_id=:id AND registration_version=:version AND fixed_at IS NULL AND cancelled_at IS NULL
                """, parameters);
        if (changed == 1) {
            append(registrationId, version, Action.PRICE_FIXED, at, null);
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancel(long registrationId, long version, UUID cancellationEventId, Instant at) {
        var parameters = key(registrationId, version).addValue("at", timestamp(at));
        int changed = jdbc.update("""
                UPDATE cancha_booking_cycles SET status='CANCELLED',cancelled_at=:at
                WHERE registration_id=:id AND registration_version=:version AND cancelled_at IS NULL
                """, parameters);
        if (changed == 1) {
            append(registrationId, version, Action.CANCELLED, at, cancellationEventId);
        }
    }

    @Override
    public List<Cycle> cycles(long eventId) {
        return jdbc.query("SELECT * FROM cancha_booking_cycles WHERE event_id=:event ORDER BY registered_at,registration_id,registration_version",
                Map.of("event", eventId), (rs, row) -> cycle(rs));
    }

    @Override
    public List<Cycle> activeCyclesForPlayer(long playerId) {
        return jdbc.query("""
                SELECT c.* FROM cancha_booking_cycles c JOIN tournament_registrations_db r
                  ON r.id=c.registration_id AND r.cancellation_version=c.registration_version
                WHERE c.player_id=:player AND r.player_id=:player AND r.is_active AND c.cancelled_at IS NULL
                ORDER BY c.starts_at,c.registration_id
                """, Map.of("player", playerId), (rs, row) -> cycle(rs));
    }

    @Override
    public List<Entry> history(long eventId) {
        return jdbc.query("""
                SELECT h.* FROM cancha_booking_history h JOIN cancha_booking_cycles c
                  USING (registration_id,registration_version) WHERE c.event_id=:event ORDER BY h.id
                """, Map.of("event", eventId), (rs, row) -> new Entry(rs.getLong("id"), rs.getLong("registration_id"),
                rs.getLong("registration_version"), Action.valueOf(rs.getString("action")), instant(rs, "occurred_at"),
                instant(rs, "starts_at"),
                RegistrationStatus.valueOf(rs.getString("status")), price(rs), rs.getObject("cancellation_event_id", UUID.class)));
    }

    private void append(long registrationId, long version, Action action, Instant at, UUID cancellationEventId) {
        jdbc.update("""
                INSERT INTO cancha_booking_history
                  (registration_id,registration_version,action,occurred_at,starts_at,status,tariff_code,duration_minutes,
                   standard_amount,currency,discount_percentage,discount_amount,final_amount,configuration_revision,
                   early_booking,offer_deadline,cancellation_event_id)
                SELECT c.registration_id,c.registration_version,:action,:at,
                  COALESCE((t.fecha_inicio + t.hora_inicio) AT TIME ZONE t.time_zone,c.starts_at),
                  c.status,c.tariff_code,c.duration_minutes,c.standard_amount,c.currency,c.discount_percentage,
                  c.discount_amount,c.final_amount,c.configuration_revision,c.early_booking,c.offer_deadline,:cancellation
                FROM cancha_booking_cycles c LEFT JOIN tournaments_db t ON t.id=c.event_id
                WHERE c.registration_id=:id AND c.registration_version=:version
                """, key(registrationId, version).addValue("action", action.name()).addValue("at", timestamp(at))
                .addValue("cancellation", cancellationEventId));
    }

    private Cycle cycle(ResultSet rs) throws SQLException {
        return new Cycle(rs.getLong("registration_id"), rs.getLong("registration_version"), rs.getLong("event_id"),
                rs.getLong("player_id"), instant(rs, "registered_at"), instant(rs, "starts_at"),
                Channel.valueOf(rs.getString("channel")), RegistrationStatus.valueOf(rs.getString("status")),
                price(rs), instant(rs, "fixed_at"), instant(rs, "cancelled_at"));
    }

    private Price price(ResultSet rs) throws SQLException {
        return new Price(rs.getString("tariff_code"), rs.getInt("duration_minutes"), rs.getBigDecimal("standard_amount"),
                rs.getString("currency"), rs.getBigDecimal("discount_percentage"), rs.getBigDecimal("discount_amount"),
                rs.getBigDecimal("final_amount"), rs.getLong("configuration_revision"), rs.getBoolean("early_booking"),
                instant(rs, "offer_deadline"));
    }

    private MapSqlParameterSource price(MapSqlParameterSource parameters, Price price) {
        return parameters.addValue("code", price.tariffCode()).addValue("duration", price.durationMinutes())
                .addValue("standard", price.standardAmount()).addValue("currency", price.currency())
                .addValue("percentage", price.discountPercentage()).addValue("discount", price.discountAmount())
                .addValue("total", price.finalAmount()).addValue("revision", price.configurationRevision())
                .addValue("early", price.earlyBooking()).addValue("deadline", timestamp(price.offerDeadline()));
    }

    private MapSqlParameterSource key(long registrationId, long version) {
        return new MapSqlParameterSource().addValue("id", registrationId).addValue("version", version);
    }

    private Set<String> csv(String value) {
        return value.isEmpty() ? Set.of() : Set.copyOf(Arrays.asList(value.split(",")));
    }

    // Nullable значения передаются между JDBC и nullable полями снимка без подстановки времени.
    private Timestamp timestamp(Instant value) { return value == null ? null : Timestamp.from(value); }
    private Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
