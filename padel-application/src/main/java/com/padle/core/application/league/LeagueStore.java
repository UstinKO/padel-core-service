package com.padle.core.application.league;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public interface LeagueStore {
    Optional<Instant> cutoff(boolean lock);
    List<Player> players();
    List<Game> liveGames();
    List<RatingAdjustment> ratingAdjustments();
    boolean rosterChangeExists(UUID requestId);
    String insertPlayer(String label, int league, int baseline);
    void updateMembership(String ref, int league, boolean archived);
    void saveRosterChange(RosterChange change);
    Optional<Long> rosterDelegate();
    void setRosterDelegate(Long accountId, long ownerId);
    List<Game> archiveGames();
    List<Review> reviews();
    void insertDay(UUID id, Long publisher, String publisherKey, Instant playedAt);
    void insertGame(String id, UUID dayId, int position, Instant playedAt, Score score);
    void saveRating(String gameId, List<Integer> opening, List<Integer> closing);
    void saveReview(Review review, int version);
    void correct(Game game, int scoreA, int scoreB, boolean voided, String moderator, String reason);
    boolean accountExists(long accountId);
    void link(String ref, long accountId);
    boolean isScorekeeper(long accountId);
    List<Long> scorekeepers();
    void grantScorekeeper(long accountId, String grantedBy);
    void revokeScorekeeper(long accountId);

    record Player(String ref, String label, Integer league, int baseline, boolean archived, Long accountId,
                  String firstName, String lastName) {
        public Player {
            firstName = Objects.requireNonNullElse(firstName, "").strip();
            lastName = Objects.requireNonNullElse(lastName, "").strip();
        }

        public String profileName() {
            String fullName = (firstName + " " + lastName).strip();
            return fullName.isEmpty() ? null : fullName;
        }

        public String displayName() {
            return Objects.requireNonNullElse(profileName(), label);
        }
    }
    record RatingAdjustment(String ref, int rating, Instant recordedAt) {}
    record RosterState(Integer league, Integer rating, Boolean archived) {}
    record RosterChange(UUID requestId, String ref, RosterState previous, RosterState current,
                        long authorId, RosterAuthor authorKind, String reason, Instant recordedAt) {}
    record Score(List<String> players, Integer a, Integer b) {}
    record Game(String id, UUID dayId, String archiveDay, int position, Instant playedAt, Long publisher, String publisherKey,
                Score score, List<Integer> opening, List<Integer> closing, int version, boolean voided) {}
    record Review(String gameId, String playerRef, Decision decision, String reason) {}

    enum RosterAuthor { OWNER, PLAYER }

    enum Decision { CONFIRMED, REPORTED }
}
