package com.padle.core.application.community;

import com.padle.core.application.community.AwardModels.*;
import static com.padle.core.application.community.AwardException.Code.*;
import java.time.Clock;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@Transactional(readOnly = true)
public class AwardService {
    private static final Set<Long> STABLE = Set.of(223L,320L,165L,225L,119L,522L,358L,126L,192L,300L);
    private final AwardStore store;
    private final Settings settings;
    private final Clock clock;
    public AwardService(AwardStore store, Settings settings, Clock clock) {
        this.store = store; this.settings = settings; this.clock = clock;
    }
    public Settings settings() { return settings; }
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Results results() {
        var counts = store.counts(settings.year());
        var categories = Arrays.stream(Category.values()).map(category -> result(category, counts)).toList();
        return new Results(settings.year(), isOpen(), settings.closesAt(), clock.instant(), categories);
    }
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VoteBreakdown voteBreakdown(Category category) {
        var result = result(category, store.counts(settings.year()));
        var votes = store.voteDetails(settings.year(), category).stream()
                .map(vote -> new VoteDetail(vote.voterId(), vote.voterName(),
                        canonicalCandidate(vote.candidate()), vote.updatedAt())).toList();
        long voterCount = votes.stream().mapToLong(VoteDetail::voterId).distinct().count();
        var detailed = votes.stream().collect(Collectors.groupingBy(
                vote -> candidateKey(vote.candidate()), Collectors.counting()));
        var aggregated = result.candidates().stream().filter(row -> row.votes() > 0)
                .collect(Collectors.toMap(row -> candidateKey(row.candidate()), RankedCandidate::votes));
        boolean reconciled = voterCount == votes.size() && result.totalVotes() == votes.size()
                && detailed.equals(aggregated);
        return new VoteBreakdown(settings.year(), clock.instant(), result, voterCount, reconciled, votes);
    }
    private CategoryResult result(Category category, List<CandidateCount> counts) {
        var selected = counts.stream().filter(count -> count.category() == category).toList();
        var totals = selected.stream().collect(Collectors.toMap(
                count -> candidateKey(count.candidate()), CandidateCount::votes, Long::sum));
        var candidates = Stream.concat(suggestions(OptionalLong.empty(), category).stream(),
                        selected.stream().map(CandidateCount::candidate).map(this::canonicalCandidate))
                .collect(Collectors.toMap(AwardService::candidateKey, Function.identity(),
                        (first, latest) -> latest, LinkedHashMap::new));
        long highest = totals.values().stream().mapToLong(Long::longValue).max().orElse(0);
        var ranked = candidates.values().stream().map(candidate -> {
            long votes = totals.getOrDefault(candidateKey(candidate), 0L);
            return new RankedCandidate(candidate, votes, votes > 0 && votes == highest);
        }).sorted(Comparator.comparingLong(RankedCandidate::votes).reversed()
                .thenComparing(row -> row.candidate().name().toLowerCase(Locale.ROOT))
                .thenComparing(row -> candidateKey(row.candidate()))).toList();
        return new CategoryResult(category, totals.values().stream().mapToLong(Long::longValue).sum(), ranked);
    }
    private Candidate canonicalCandidate(Candidate candidate) {
        if (candidate.id() != null && canonical(candidate.id()) != candidate.id()) {
            return store.candidate(canonical(candidate.id())).orElse(candidate);
        }
        return candidate;
    }
    private static String candidateKey(Candidate candidate) {
        return candidate.id() != null ? "profile:" + canonical(candidate.id()) : "guest:" + candidate.guestCandidateKey();
    }
    public List<PublicBallot> publicBallots() {
        return Arrays.stream(Category.values())
                .map(category -> new PublicBallot(category, suggestions(OptionalLong.empty(),category))).toList();
    }
    public Overview overview(long playerId) {
        return new Overview(settings.year(), isOpen(), settings.closesAt(), settings.selfVoting(),
                Arrays.stream(Category.values()).map(c -> new Ballot(c, isOpen(), suggestions(OptionalLong.of(playerId),c))).toList(),
                store.votes(settings.year(),playerId));
    }
    private List<Candidate> suggestions(OptionalLong playerId, Category category) {
        var initial = suggested(category).stream().map(store::candidate).flatMap(Optional::stream);
        var profiles = uniqueProfiles(Stream.concat(initial,store.suggestions(settings.year(),category).stream()),playerId);
        return Stream.concat(profiles,store.guestCandidates(settings.year(),category).stream()).toList();
    }
    public List<Candidate> search(long playerId, Category category, String query) {
        var value = query == null ? "" : query.strip();
        if (value.length() < 2 || value.length() > 100) return List.of();
        var profiles = uniqueProfiles(Stream.concat(store.search(value).stream(),
                AwardAliases.matching(value).stream().map(store::candidate).flatMap(Optional::stream)),OptionalLong.of(playerId));
        var guests = store.guestCandidates(settings.year(),category).stream()
                .filter(p -> AwardAliases.matchesGuest(p,value));
        return Stream.concat(profiles,guests).limit(50).toList();
    }
    private Stream<Candidate> uniqueProfiles(Stream<Candidate> candidates,OptionalLong playerId) {
        return candidates.filter(p -> canonical(p.id()) == p.id())
                .filter(p -> playerId.isEmpty() || settings.selfVoting() != SelfVoting.FORBIDDEN || p.id() != canonical(playerId.orElseThrow()))
                .collect(Collectors.toMap(Candidate::id,Function.identity(),(first,latest)->latest,LinkedHashMap::new))
                .values().stream();
    }
    @Transactional
    public Vote vote(long playerId, Category category, long candidateId, long version) {
        return vote(playerId,category,Long.valueOf(candidateId),null,version);
    }
    @Transactional
    public Vote vote(long playerId, Category category, Long candidateId, String guestKey, long version) {
        store.lockPlayer(playerId);
        if (!isOpen()) throw new AwardException(CLOSED);
        if (version < 0 || (candidateId == null) == (guestKey == null)) throw new AwardException(INVALID_CANDIDATE);
        var previous = store.votes(settings.year(),playerId).stream().filter(v -> v.category() == category).findFirst();
        if (guestKey != null) {
            if (store.guestCandidates(settings.year(),category).stream().noneMatch(c -> guestKey.equals(c.guestCandidateKey())))
                throw new AwardException(INVALID_CANDIDATE);
            if (previous.filter(v -> guestKey.equals(v.guestCandidateKey())).isPresent()) return previous.orElseThrow();
            requireVersion(previous,version);
            return store.saveGuest(settings.year(),playerId,category,guestKey,version + 1);
        }
        long target = canonical(candidateId);
        if (store.candidate(target).isEmpty()) throw new AwardException(INVALID_CANDIDATE);
        if (settings.selfVoting() == SelfVoting.FORBIDDEN && target == canonical(playerId)) throw new AwardException(SELF_VOTE);
        if (previous.filter(v -> v.candidateId() != null && v.candidateId() == target).isPresent()) return previous.orElseThrow();
        requireVersion(previous,version);
        return store.save(settings.year(),playerId,category,target,version + 1);
    }
    private static void requireVersion(java.util.Optional<Vote> previous,long version) {
        if (previous.map(Vote::version).orElse(0L) != version) throw new AwardException(VERSION_CONFLICT);
    }
    public List<Eligibility> eligibility() { return store.eligibility(settings.year()); }
    @Transactional
    public void eligibility(long playerId, boolean voter, boolean candidate, long actorId) {
        long target = canonical(playerId);
        if (store.candidate(target).isEmpty()) throw new AwardException(INVALID_CANDIDATE);
        store.eligibility(settings.year(),target,voter,candidate,actorId);
    }
    @Transactional
    public long propose(long playerId, String text) {
        var value = text == null ? "" : text.strip();
        if (value.isEmpty() || value.length() > 1500) throw new AwardException(INVALID_PROPOSAL);
        return store.propose(settings.year(),playerId,value);
    }
    public List<Proposal> proposals() { return store.proposals(settings.year()); }
    private boolean isOpen() { return settings.open() && clock.instant().isBefore(settings.closesAt()); }
    private static long canonical(long id) { return id == 383 ? 174 : id; }
    private static List<Long> suggested(Category c) {
        return switch(c) {
            case STABILITY -> STABLE.stream().sorted().toList();
            case OPPONENTS_NIGHTMARE -> List.of(126L,192L,522L);
            case DREAM_PARTNER -> List.of(208L,38L,249L,219L,221L);
            case FIRE_ON_COURT -> List.of(169L,208L,288L,218L);
            case WOMEN_PLAYER_YEAR -> List.of();
        };
    }
}
