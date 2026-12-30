package com.padle.core.padelcoreservice.controller.league;

import com.padle.core.application.league.LeagueAnnouncements.Photo;
import com.padle.core.application.identity.PlayerDirectory;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.league.LeagueScore;
import com.padle.core.application.league.LeagueReportPeriod;
import com.padle.core.application.league.LeagueStore;
import com.padle.core.application.league.LeagueStore.Decision;
import com.padle.core.application.league.LeagueStore.Game;
import com.padle.core.application.league.LeagueStore.Player;
import com.padle.core.application.league.LeagueStore.RatingAdjustment;
import com.padle.core.application.league.LeagueStore.Review;
import com.padle.core.application.league.LeagueStore.RosterAuthor;
import com.padle.core.application.league.LeagueStore.RosterChange;
import com.padle.core.application.league.LeagueStore.RosterState;
import com.padle.core.application.league.LeagueStore.Score;
import com.padle.core.padelcoreservice.league.LeagueTelegramAnnouncements;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class LeagueService {
    private static final int HISTORY_PAGE = 24;
    private static final int MAX_MANUAL_RATING = 1_000_000;
    private static final Pattern TELEGRAM_HANDLE = Pattern.compile("[A-Za-z0-9_]{1,32}");
    private final LeagueStore store;
    private final LeagueTelegramAnnouncements announcements;
    private final PlayerDirectory directory;
    private final PlayerProfiles profiles;
    private final long scoreEntryAccountId;
    private final long rosterOwnerId;
    private final boolean playerSelfServiceEnabled;

    public LeagueService(LeagueStore store, LeagueTelegramAnnouncements announcements,
                         PlayerDirectory directory, PlayerProfiles profiles,
                         @Value("${app.league.score-entry-account-id}") long scoreEntryAccountId,
                         @Value("${app.league.roster-owner-id}") long rosterOwnerId,
                         @Value("${app.league.player-self-service-enabled:false}") boolean playerSelfServiceEnabled) {
        this.store = store;
        this.announcements = announcements;
        this.directory = directory;
        this.profiles = profiles;
        this.scoreEntryAccountId = scoreEntryAccountId;
        this.rosterOwnerId = rosterOwnerId;
        this.playerSelfServiceEnabled = playerSelfServiceEnabled;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public View view(Actor actor, int offset, Instant from, Instant until) {
        var players = store.players();
        var live = store.liveGames();
        var ratings = ratingsAtPresent(players, live, false);
        var roster = players.stream().map(player -> new Standing(player.ref(), player.label(),
                        player.league(), ratings.get(player.ref()), player.archived(),
                        player.accountId() != null && player.accountId().equals(actor.id()),
                        actor.admin() ? player.accountId() : null, player.profileName()))
                .toList();
        var reviews = store.reviews().stream().collect(Collectors.groupingBy(Review::gameId));
        boolean scorekeeper = canPublishForOthers(actor);
        var history = Stream.concat(reverse(live), reverse(store.archiveGames()))
                .filter(game -> from == null || !game.playedAt().isBefore(from))
                .filter(game -> until == null || game.playedAt().isBefore(until))
                .skip(offset).limit(HISTORY_PAGE + 1L)
                .map(game -> history(game, players, reviews.getOrDefault(game.id(), List.of()), actor, scorekeeper))
                .toList();
        boolean canEnterScores = scorekeeper || (allowsScoreEntry(actor) && actor.id() != null && players.stream()
                .anyMatch(player -> isActiveDoublesPlayer(player) && actor.id().equals(player.accountId())));
        return new View(store.cutoff(false).orElse(null), roster, history.stream().limit(HISTORY_PAGE).toList(),
                history.size() > HISTORY_PAGE, actor.admin(), canEnterScores, scorekeeper, canManageRoster(actor),
                isRosterOwner(actor));
    }

    @Transactional
    public List<HistoryGame> publish(Actor actor, Publication request) {
        return publish(actor, request, null);
    }

    @Transactional
    public List<HistoryGame> publish(Actor actor, Publication request, Photo photo) {
        require(allowsScoreEntry(actor) && (actor.id() != null || actor.admin()), "forbidden");
        Instant cutoff = lock();
        String publisherKey = actor.id() == null ? "admin:" + actor.name() : "player:" + actor.id();
        require(request.id() != null && request.scores() != null && !request.scores().isEmpty()
                && request.scores().size() <= 30, "score");
        List<Game> existing = store.liveGames().stream().filter(game -> request.id().equals(game.dayId())).toList();
        if (!existing.isEmpty()) {
            require(publisherKey.equals(existing.get(0).publisherKey()), "forbidden");
            return receipt(existing, store.players(), actor);
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        require(request.playedAt()==null || request.playedLocalAt()==null,"date");
        Instant playedAt = request.playedLocalAt() != null
                ? request.playedLocalAt().atZone(LeagueReportPeriod.CLUB_TIME).toInstant().truncatedTo(ChronoUnit.MICROS)
                : request.playedAt() == null ? now : request.playedAt().truncatedTo(ChronoUnit.MICROS);
        require(playedAt.isAfter(cutoff) && !playedAt.isAfter(now), "date");
        var players = store.players();
        Map<String, Long> activePlayers = new HashMap<>();
        players.stream().filter(LeagueService::isActiveDoublesPlayer)
                .forEach(player -> activePlayers.put(player.ref(), player.accountId()));
        var first = request.scores().get(0);
        require(first != null && validPlayers(first, activePlayers), "players");
        var participants = new HashSet<>(first.players());
        require(canPublishForOthers(actor) || participants.stream().anyMatch(ref -> actor.id().equals(activePlayers.get(ref))),
                "forbidden");
        var leagues = players.stream().filter(player -> participants.contains(player.ref())).map(Player::league)
                .collect(Collectors.toSet());
        Integer publicationLeague = request.league();
        if (publicationLeague != null) {
            require(leagues.contains(publicationLeague), "publicationLeague");
        } else if (leagues.size() == 1) {
            publicationLeague = leagues.iterator().next();
        }
        for (var score : request.scores()) {
            require(score != null && validPlayers(score, activePlayers)
                    && participants.equals(new HashSet<>(score.players())), "players");
            validateScore(score.a(), score.b());
        }

        store.insertDay(request.id(), actor.id(), publisherKey, playedAt);
        for (int index = 0; index < request.scores().size(); index++) {
            store.insertGame(request.id() + "-" + (index + 1), request.id(), index + 1, playedAt,
                    request.scores().get(index));
        }
        replay(players);
        var published = receipt(store.liveGames().stream().filter(game -> request.id().equals(game.dayId())).toList(),
                players, actor);
        announcements.enqueue(request.id(), publicationLeague, published, players, photo);
        return published;
    }

    private List<HistoryGame> receipt(List<Game> games, List<Player> players, Actor actor) {
        var reviews = store.reviews().stream().collect(Collectors.groupingBy(Review::gameId));
        boolean scorekeeper = canPublishForOthers(actor);
        return games.stream().map(game -> history(game, players, reviews.getOrDefault(game.id(), List.of()), actor, scorekeeper))
                .toList();
    }

    @Transactional
    public void review(Actor actor, String gameId, Response request) {
        lock();
        var game = liveGame(gameId, request.version());
        require(!game.voided() && request.decision() != null, "score");
        require(actor.id() != null, "forbidden");
        var ref = store.players().stream()
                .filter(player -> actor.id().equals(player.accountId()) && game.score().players().contains(player.ref()))
                .map(Player::ref).findFirst().orElseThrow(() -> new Rejected("forbidden"));
        if (request.decision() == Decision.CONFIRMED) {
            require(!actor.id().equals(game.publisher()), "forbidden");
        }
        String reason = request.decision() == Decision.REPORTED ? note(request.reason()) : "";
        store.saveReview(new Review(game.id(), ref, request.decision(), reason), game.version());
    }

    @Transactional
    public void correct(Actor actor, String gameId, Correction request) {
        require(actor.admin() && canPublishForOthers(actor), "forbidden");
        lock();
        var game = liveGame(gameId, request.version());
        Integer scoreA = request.voided() ? game.score().a() : request.a();
        Integer scoreB = request.voided() ? game.score().b() : request.b();
        saveCorrection(actor, game, scoreA, scoreB, request.voided(), request.reason());
    }

    @Transactional
    public void voidResult(Actor actor, String gameId, Cancellation request) {
        require(canPublishForOthers(actor), "forbidden");
        lock();
        var game = liveGame(gameId, request.version());
        require(!game.voided(), "version");
        saveCorrection(actor, game, game.score().a(), game.score().b(), true, request.reason());
    }

    private void saveCorrection(Actor actor, Game game, Integer scoreA, Integer scoreB, boolean voided, String reason) {
        String auditReason = note(reason);
        validateScore(scoreA, scoreB);
        store.correct(game, scoreA, scoreB, voided, actor.name(), auditReason);
        replay(store.players());
    }

    @Transactional
    public void link(Actor actor, String ref, long accountId) {
        require(actor.admin(), "forbidden");
        lock();
        var players = store.players();
        require(players.stream().anyMatch(player -> player.ref().equals(ref)), "players");
        require(accountId > 0 && store.accountExists(accountId), "account");
        require(players.stream().noneMatch(player -> player.ref().charAt(0) == ref.charAt(0)
                && !player.ref().equals(ref) && Objects.equals(player.accountId(), accountId)), "account");
        store.link(ref, accountId);
    }

    public boolean playerSelfServiceEnabled() {
        return playerSelfServiceEnabled;
    }

    @Transactional
    public boolean linkTelegramParticipant(long accountId, String telegramUsername) {
        if (!playerSelfServiceEnabled || store.cutoff(true).isEmpty()) return false;
        var doubles = store.players().stream().filter(player -> player.league() != null).toList();
        var current = doubles.stream().filter(player -> Objects.equals(player.accountId(), accountId)).findFirst();
        if (current.isPresent()) return isActiveDoublesPlayer(current.get());

        if (telegramUsername == null || !TELEGRAM_HANDLE.matcher(telegramUsername).matches()) return false;
        String handle = "@" + telegramUsername;
        var matches = doubles.stream().filter(LeagueService::isActiveDoublesPlayer)
                .filter(player -> handle.equalsIgnoreCase(player.label().strip())).toList();
        if (matches.size() != 1 || matches.get(0).accountId() != null) return false;

        store.link(matches.get(0).ref(), accountId);
        return true;
    }

    @Transactional(readOnly = true)
    public List<ScorekeeperAccount> scorekeepers(Actor actor) {
        require(actor.admin(), "forbidden");
        return store.scorekeepers().stream().map(profiles::findById).flatMap(Optional::stream)
                .map(LeagueService::scorekeeperAccount).toList();
    }

    @Transactional(readOnly = true)
    public List<ScorekeeperAccount> scorekeeperCandidates(Actor actor, String query) {
        require(actor.admin(), "forbidden");
        require(query.length() <= 100, "account");
        String term = query.strip();
        if (term.length() < 2) {
            return List.of();
        }
        var assigned = new HashSet<>(store.scorekeepers());
        return directory.activePlayers(term, 20).stream().filter(LeagueService::canBecomeScorekeeper)
                .filter(profile -> !assigned.contains(profile.id())).map(LeagueService::scorekeeperAccount).toList();
    }

    @Transactional
    public void setScorekeeper(Actor actor, long accountId, boolean enabled) {
        require(actor.admin(), "forbidden");
        // При наличии рейтинга изменение права сериализуется с публикацией.
        store.cutoff(true);
        if (enabled) {
            require(profiles.findById(accountId).filter(LeagueService::canBecomeScorekeeper).isPresent(), "account");
            store.grantScorekeeper(accountId, actor.name());
        } else {
            store.revokeScorekeeper(accountId);
        }
    }

    @Transactional
    public void addPlayer(Actor actor, NewPlayer request) {
        lockRoster(actor);
        require(request.id() != null, "rosterInput");
        String label = request.label() == null ? "" : request.label().strip();
        require(!label.isEmpty() && label.length() <= 100 && label.codePoints().noneMatch(Character::isISOControl),
                "rosterInput");
        var initial = new RosterState(request.league(), request.rating(), false);
        validateRosterState(initial);
        if (store.rosterChangeExists(request.id())) {
            return;
        }
        String ref = store.insertPlayer(label, initial.league(), initial.rating());
        recordRosterChange(actor, request.id(), ref, new RosterState(null, null, null), initial, "");
    }

    @Transactional
    public void updatePlayer(Actor actor, String ref, PlayerUpdate request) {
        lockRoster(actor);
        require(request.id() != null && request.previous() != null, "rosterInput");
        validateRosterState(request.current());
        if (store.rosterChangeExists(request.id())) {
            return;
        }
        var players = store.players();
        var player = players.stream().filter(item -> item.ref().equals(ref) && item.league() != null)
                .findFirst().orElseThrow(() -> new Rejected("missing"));
        var ratings = ratingsAtPresent(players, store.liveGames(), false);
        var previous = new RosterState(player.league(), ratings.get(ref), player.archived());
        require(previous.equals(request.previous()), "rosterVersion");
        var current = request.current();
        if (previous.equals(current)) {
            return;
        }
        String reason = previous.rating().equals(current.rating()) ? "" : note(request.reason());
        if (!previous.league().equals(current.league()) || !previous.archived().equals(current.archived())) {
            store.updateMembership(ref, current.league(), current.archived());
        }
        recordRosterChange(actor, request.id(), ref, previous, current, reason);
    }

    @Transactional(readOnly = true)
    public RosterAccess rosterAccess(Actor actor) {
        require(isRosterOwner(actor), "forbidden");
        var account = store.rosterDelegate().flatMap(profiles::findById)
                .map(LeagueService::scorekeeperAccount).orElse(null);
        return new RosterAccess(account);
    }

    @Transactional(readOnly = true)
    public List<ScorekeeperAccount> rosterCandidates(Actor actor, String query) {
        require(isRosterOwner(actor), "forbidden");
        require(query.length() <= 100, "account");
        String term = query.strip();
        if (term.length() < 2) {
            return List.of();
        }
        Long assigned = store.rosterDelegate().orElse(null);
        return directory.activePlayers(term, 20).stream().filter(LeagueService::canBecomeScorekeeper)
                .filter(profile -> !Objects.equals(profile.id(), assigned)).map(LeagueService::scorekeeperAccount).toList();
    }

    @Transactional
    public void setRosterDelegate(Actor actor, Long accountId) {
        require(isRosterOwner(actor), "forbidden");
        lock();
        if (accountId != null) {
            require(profiles.findById(accountId).filter(LeagueService::canBecomeScorekeeper).isPresent(), "account");
        }
        store.setRosterDelegate(accountId, actor.ownerId());
    }

    private void lockRoster(Actor actor) {
        require(canManageRoster(actor), "forbidden");
        lock();
        require(canManageRoster(actor), "forbidden");
    }

    public boolean canManageRoster(Actor actor) {
        return isRosterOwner(actor) || (rosterOwnerId > 0 && actor.id() != null && store.rosterDelegate()
                .filter(actor.id()::equals).flatMap(profiles::findById).filter(LeagueService::canBecomeScorekeeper).isPresent());
    }

    private boolean isRosterOwner(Actor actor) {
        return rosterOwnerId > 0 && actor.admin() && Objects.equals(actor.ownerId(), rosterOwnerId);
    }

    private void recordRosterChange(Actor actor, UUID requestId, String ref, RosterState previous,
                                    RosterState current, String reason) {
        boolean owner = isRosterOwner(actor);
        long authorId = owner ? actor.ownerId() : actor.id();
        var kind = owner ? RosterAuthor.OWNER : RosterAuthor.PLAYER;
        store.saveRosterChange(new RosterChange(requestId, ref, previous, current, authorId, kind, reason,
                Instant.now().truncatedTo(ChronoUnit.MICROS)));
    }

    private static void validateRosterState(RosterState state) {
        require(state != null && state.league() != null && state.league() >= 1 && state.league() <= 3
                && state.rating() != null && state.rating() >= -MAX_MANUAL_RATING && state.rating() <= MAX_MANUAL_RATING
                && state.archived() != null, "rosterInput");
    }

    private boolean canPublishForOthers(Actor actor) {
        if (scoreEntryAccountId != 0) {
            return Objects.equals(actor.id(), scoreEntryAccountId);
        }
        return actor.admin() || (actor.id() != null && store.isScorekeeper(actor.id()));
    }

    private boolean allowsScoreEntry(Actor actor) {
        if (scoreEntryAccountId == 0 || Objects.equals(actor.id(), scoreEntryAccountId)) return true;
        return playerSelfServiceEnabled && actor.id() != null
                && profiles.findById(actor.id()).filter(LeagueService::canBecomeScorekeeper).isPresent();
    }

    private static boolean canBecomeScorekeeper(Profile profile) {
        return profile.activo() && profile.emailConfirmado() && !profile.isGuestAccount();
    }

    private static ScorekeeperAccount scorekeeperAccount(Profile profile) {
        return new ScorekeeperAccount(profile.id(), profile.getNombreCompleto(), profile.email());
    }

    private Instant lock() {
        return store.cutoff(true).orElseThrow(() -> new Rejected("unavailable"));
    }

    private Game liveGame(String id, int version) {
        var game = store.liveGames().stream().filter(item -> item.id().equals(id)).findFirst()
                .orElseThrow(() -> new Rejected("missing"));
        require(game.version() == version, "version");
        return game;
    }

    private void replay(List<Player> players) {
        ratingsAtPresent(players, store.liveGames(), true);
    }

    private Map<String, Integer> ratingsAtPresent(List<Player> players, List<Game> games, boolean recalculate) {
        var ratings = initialRatings(players);
        var adjustments = new ArrayDeque<>(store.ratingAdjustments());
        for (var game : games) {
            while (!adjustments.isEmpty() && adjustments.getFirst().recordedAt().isBefore(game.playedAt())) {
                applyAdjustment(ratings, adjustments.removeFirst());
            }
            var refs = game.score().players();
            var closing = recalculate ? recalculate(game, refs.stream().map(ratings::get).toList()) : game.closing();
            applyClosing(ratings, refs, closing);
        }
        adjustments.forEach(adjustment -> applyAdjustment(ratings, adjustment));
        return ratings;
    }

    private List<Integer> recalculate(Game game, List<Integer> opening) {
        var closing = game.voided() ? opening : LeagueScore.apply(opening, game.score().a(), game.score().b());
        if (!opening.equals(game.opening()) || !closing.equals(game.closing())) {
            store.saveRating(game.id(), opening, closing);
        }
        return closing;
    }

    private static void applyAdjustment(Map<String, Integer> ratings, RatingAdjustment adjustment) {
        ratings.put(adjustment.ref(), adjustment.rating());
    }

    private static Map<String, Integer> initialRatings(List<Player> players) {
        return players.stream().collect(Collectors.toMap(Player::ref, Player::baseline));
    }

    private static void applyClosing(Map<String, Integer> ratings, List<String> refs, List<Integer> closing) {
        for (int index = 0; index < refs.size(); index++) {
            ratings.put(refs.get(index), closing.get(index));
        }
    }

    private static Stream<Game> reverse(List<Game> games) {
        var reversed = new ArrayList<>(games);
        Collections.reverse(reversed);
        return reversed.stream();
    }

    private HistoryGame history(Game game, List<Player> players, List<Review> reviews, Actor actor, boolean scorekeeper) {
        boolean archive = game.dayId() == null;
        var ownRef = players.stream().filter(player -> actor.id() != null && actor.id().equals(player.accountId())
                && game.score().players().contains(player.ref())).map(Player::ref).findFirst();
        boolean own = ownRef.isPresent();
        boolean publisher = actor.id() != null && actor.id().equals(game.publisher());
        var response = reviews.stream().filter(review -> ownRef.filter(review.playerRef()::equals).isPresent())
                .findFirst().orElse(null);
        int confirmed = (int) reviews.stream().filter(review -> review.decision() == Decision.CONFIRMED).count();
        int reported = (int) reviews.stream().filter(review -> review.decision() == Decision.REPORTED).count();
        boolean publisherParticipated = game.publisher() != null && players.stream().anyMatch(player ->
                game.publisher().equals(player.accountId()) && game.score().players().contains(player.ref()));
        int required = game.score().players().size() - (publisherParticipated ? 1 : 0);
        String status = archive ? "archive" : game.voided() ? "voided"
                : reported > 0 ? "reported" : confirmed >= required ? "confirmed" : "published";
        return new HistoryGame(game.id(), archive ? game.archiveDay() : game.dayId().toString(), game.playedAt(), game.score(), game.opening(), game.closing(),
                game.version(), status, confirmed, required, own && !publisher && !archive && !game.voided(),
                own && !archive && !game.voided(), response == null ? null : response.decision(),
                actor.admin() && scorekeeper && !archive, scorekeeper && !archive && !game.voided(),
                actor.admin() ? reviews : List.of());
    }

    private static boolean validPlayers(Score score, Map<String, Long> available) {
        return score.players() != null && score.players().size() == 4
                && new HashSet<>(score.players()).size() == 4 && available.keySet().containsAll(score.players());
    }

    private static boolean isActiveDoublesPlayer(Player player) {
        return !player.archived() && player.league() != null;
    }

    private static void validateScore(Integer a, Integer b) {
        require(a != null && b != null && a >= 0 && a <= 99 && b >= 0 && b <= 99 && a + b > 0, "score");
    }

    private static String note(String value) {
        require(value != null && !value.isBlank() && value.length() <= 500, "reason");
        return value.strip();
    }

    private static void require(boolean allowed, String code) {
        if (!allowed) {
            throw new Rejected(code);
        }
    }

    public record Actor(Long id, String name, boolean admin, Long ownerId) {
        public Actor(Long id, String name, boolean admin) {
            this(id, name, admin, null);
        }
    }
    public record Publication(UUID id, Instant playedAt, List<Score> scores, Integer league, LocalDateTime playedLocalAt) {
        public Publication(UUID id, Instant playedAt, List<Score> scores, Integer league) {
            this(id,playedAt,scores,league,null);
        }
        public Publication(UUID id, Instant playedAt, List<Score> scores) {
            this(id,playedAt,scores,null,null);
        }
    }
    public record Response(int version, Decision decision, String reason) {}
    public record Correction(int version, Integer a, Integer b, boolean voided, String reason) {}
    public record Cancellation(int version, String reason) {}
    public record Standing(String ref, String label, Integer league, int rating, boolean archived, boolean self,
                           Long linkedAccount, String profileName) {}
    public record HistoryGame(String id, String dayId, Instant playedAt, Score score, List<Integer> opening,
                              List<Integer> closing, int version, String status, int confirmed, int required,
                              boolean canConfirm, boolean canReport, Decision response, boolean canCorrect, boolean canVoid,
                              List<Review> reviews) {}
    public record View(Instant cutoff, List<Standing> players, List<HistoryGame> history, boolean more, boolean admin,
                       boolean canEnterScores, boolean canPublishForOthers, boolean canManageRoster, boolean canAssignRoster) {}
    public record RosterAccess(ScorekeeperAccount delegate) {}
    public record NewPlayer(UUID id, String label, Integer league, Integer rating) {}
    public record PlayerUpdate(UUID id, RosterState previous, RosterState current, String reason) {}
    public record ScorekeeperAccount(long id, String name, String email) {}

    public static final class Rejected extends RuntimeException {
        public Rejected(String code) {
            super(code);
        }
    }
}
