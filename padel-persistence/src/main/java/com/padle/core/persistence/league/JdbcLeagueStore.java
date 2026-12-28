package com.padle.core.persistence.league;

import com.padle.core.application.league.LeagueStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Repository
public class JdbcLeagueStore implements LeagueStore {
    private final JdbcTemplate jdbc;

    public JdbcLeagueStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Instant> cutoff(boolean lock) {
        String statement = "SELECT cutoff FROM community_league_snapshot WHERE singleton";
        return jdbc.query(statement + (lock ? " FOR UPDATE" : ""), (rs, row) -> instant(rs, "cutoff"))
                .stream().findFirst();
    }

    @Override
    public List<Player> players() {
        return jdbc.query("""
                SELECT lp.ref, lp.label, lp.league, lp.baseline, lp.archived, lp.account_id,
                       profile.nombre, profile.apellido
                FROM community_league_player lp
                LEFT JOIN player_padel_db profile ON profile.id = lp.account_id AND profile.activo
                ORDER BY left(lp.ref, 1), CAST(substring(lp.ref, 2) AS int)
                """, (rs, row) -> player(rs));
    }

    static Player player(ResultSet rs) throws SQLException {
        String profileName = Stream.of(rs.getString("nombre"), rs.getString("apellido"))
                .filter(Objects::nonNull).map(String::strip).filter(part -> !part.isEmpty())
                .collect(Collectors.joining(" "));
        return new Player(rs.getString("ref"), rs.getString("label"), rs.getObject("league", Integer.class),
                rs.getInt("baseline"), rs.getBoolean("archived"), rs.getObject("account_id", Long.class),
                profileName.isEmpty() ? null : profileName);
    }

    @Override
    public List<Game> liveGames() {
        return jdbc.query("""
                SELECT g.*, d.publisher, d.publisher_key FROM community_league_game g JOIN community_league_day d ON g.day_id = d.id
                ORDER BY g.played_at, d.publication_order, g.position
                """, (rs, row) -> game(rs));
    }

    @Override
    public List<RatingAdjustment> ratingAdjustments() {
        return jdbc.query("""
                SELECT player_ref, rating_after, recorded_at
                FROM community_league_roster_change
                WHERE rating_before <> rating_after
                ORDER BY recorded_at, id
                """, (rs, row) -> new RatingAdjustment(rs.getString("player_ref"), rs.getInt("rating_after"),
                instant(rs, "recorded_at")));
    }

    @Override
    public boolean rosterChangeExists(UUID requestId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM community_league_roster_change WHERE request_id = ?)
                """, Boolean.class, requestId));
    }

    @Override
    public String insertPlayer(String label, int league, int baseline) {
        return jdbc.queryForObject("""
                INSERT INTO community_league_player (ref, label, league, baseline, archived)
                SELECT 'D' || (coalesce(max(cast(substring(ref, 2) AS integer)), 0) + 1), ?, ?, ?, false
                FROM community_league_player WHERE left(ref, 1) = 'D'
                RETURNING ref
                """, String.class, label, league, baseline);
    }

    @Override
    public void updateMembership(String ref, int league, boolean archived) {
        jdbc.update("UPDATE community_league_player SET league = ?, archived = ? WHERE ref = ?", league, archived, ref);
    }

    @Override
    public void saveRosterChange(RosterChange change) {
        var before = change.previous();
        var after = change.current();
        jdbc.update("""
                INSERT INTO community_league_roster_change
                 (request_id, player_ref, author_id, author_kind, reason, recorded_at,
                  league_before, league_after, rating_before, rating_after, archived_before, archived_after)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, change.requestId(), change.ref(), change.authorId(), change.authorKind().name(), change.reason(),
                utc(change.recordedAt()),
                before.league(), after.league(), before.rating(), after.rating(), before.archived(), after.archived());
    }

    @Override
    public Optional<Long> rosterDelegate() {
        return jdbc.queryForList("SELECT account_id FROM community_league_roster_delegate WHERE singleton", Long.class)
                .stream().findFirst();
    }

    @Override
    public void setRosterDelegate(Long accountId, long ownerId) {
        if (accountId == null) {
            jdbc.update("DELETE FROM community_league_roster_delegate WHERE singleton");
            return;
        }
        jdbc.update("""
                INSERT INTO community_league_roster_delegate (singleton, account_id, granted_by)
                VALUES (true, ?, ?)
                ON CONFLICT (singleton) DO UPDATE
                SET account_id = EXCLUDED.account_id, granted_by = EXCLUDED.granted_by, granted_at = now()
                WHERE community_league_roster_delegate.account_id <> EXCLUDED.account_id
                """, accountId, ownerId);
    }

    @Override
    public List<Game> archiveGames() {
        return jdbc.query("""
                SELECT g.*, NULL::bigint AS publisher, NULL::text AS publisher_key FROM community_league_game g WHERE day_id IS NULL
                ORDER BY played_at, position
                """, (rs, row) -> game(rs));
    }

    @Override
    public List<Review> reviews() {
        return jdbc.query("""
                SELECT r.game_id, r.player_ref, r.decision, r.reason FROM community_league_review r
                JOIN community_league_game g ON g.id = r.game_id AND g.version = r.version
                ORDER BY r.recorded_at, r.player_ref
                """, (rs, row) -> new Review(rs.getString("game_id"), rs.getString("player_ref"),
                Decision.valueOf(rs.getString("decision")), rs.getString("reason")));
    }

    @Override
    public void insertDay(UUID id, Long publisher, String publisherKey, Instant playedAt) {
        jdbc.update("INSERT INTO community_league_day (id, publisher, publisher_key, played_at) VALUES (?, ?, ?, ?)",
                id, publisher, publisherKey, utc(playedAt));
    }

    @Override
    public void insertGame(String id, UUID dayId, int position, Instant playedAt, Score score) {
        jdbc.update("""
                INSERT INTO community_league_game (id, day_id, position, played_at, players, score_a, score_b)
                VALUES (?, ?, ?, ?, string_to_array(?, ','), ?, ?)
                """, id, dayId, position, utc(playedAt), String.join(",", score.players()), score.a(), score.b());
    }

    @Override
    public void saveRating(String gameId, List<Integer> opening, List<Integer> closing) {
        jdbc.update("""
                UPDATE community_league_game
                SET opening = string_to_array(?, ',')::integer[], closing = string_to_array(?, ',')::integer[]
                WHERE id = ?
                """, csv(opening), csv(closing), gameId);
    }

    @Override
    public void saveReview(Review review, int version) {
        jdbc.update("""
                INSERT INTO community_league_review (game_id, version, player_ref, decision, reason)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (game_id, version, player_ref) DO UPDATE
                SET decision = EXCLUDED.decision, reason = EXCLUDED.reason, recorded_at = now()
                """, review.gameId(), version, review.playerRef(), review.decision().name(), review.reason());
    }

    @Override
    public void correct(Game game, int scoreA, int scoreB, boolean voided, String moderator, String reason) {
        jdbc.update("""
                INSERT INTO community_league_correction
                 (game_id, version, previous_a, previous_b, previous_voided, moderator, reason)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, game.id(), game.version(), game.score().a(), game.score().b(), game.voided(), moderator, reason);
        jdbc.update("""
                UPDATE community_league_game SET score_a = ?, score_b = ?, voided = ?, version = version + 1 WHERE id = ?
                """, scoreA, scoreB, voided, game.id());
    }

    @Override
    public boolean accountExists(long accountId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM player_padel_db WHERE id = ?)",
                Boolean.class, accountId));
    }

    @Override
    public void link(String ref, long accountId) {
        jdbc.update("UPDATE community_league_player SET account_id = ? WHERE ref = ?", accountId, ref);
    }

    @Override
    public boolean isScorekeeper(long accountId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM community_league_scorekeeper s JOIN player_padel_db p ON p.id = s.account_id
                    WHERE s.account_id = ? AND p.activo AND p.email_confirmado
                )
                """, Boolean.class, accountId));
    }

    @Override
    public List<Long> scorekeepers() {
        return jdbc.queryForList("SELECT account_id FROM community_league_scorekeeper ORDER BY granted_at, account_id",
                Long.class);
    }

    @Override
    public void grantScorekeeper(long accountId, String grantedBy) {
        jdbc.update("""
                INSERT INTO community_league_scorekeeper (account_id, granted_by) VALUES (?, ?)
                ON CONFLICT (account_id) DO NOTHING
                """, accountId, grantedBy);
    }

    @Override
    public void revokeScorekeeper(long accountId) {
        jdbc.update("DELETE FROM community_league_scorekeeper WHERE account_id = ?", accountId);
    }

    private static Game game(ResultSet rs) throws SQLException {
        var score = new Score(values(rs, "players", String[].class),
                rs.getInt("score_a"), rs.getInt("score_b"));
        return new Game(rs.getString("id"), rs.getObject("day_id", UUID.class), rs.getString("archive_day"), rs.getInt("position"),
                instant(rs, "played_at"), rs.getObject("publisher", Long.class), rs.getString("publisher_key"), score,
                values(rs, "opening", Integer[].class), values(rs, "closing", Integer[].class),
                rs.getInt("version"), rs.getBoolean("voided"));
    }

    private static <T> List<T> values(ResultSet rs, String column, Class<T[]> type) throws SQLException {
        Array array = rs.getArray(column);
        if (array == null) {
            return List.of();
        }
        try {
            return List.of(type.cast(array.getArray()));
        } finally {
            array.free();
        }
    }

    private static String csv(List<Integer> values) {
        return values.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
