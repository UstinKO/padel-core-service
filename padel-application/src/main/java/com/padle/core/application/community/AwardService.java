package com.padle.core.application.community;

import com.padle.core.application.community.AwardModels.*;
import static com.padle.core.application.community.AwardException.Code.*;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.springframework.transaction.annotation.Transactional;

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
    public Overview overview(long playerId) {
        return new Overview(settings.year(), isOpen(), settings.closesAt(), settings.selfVoting(),
                Arrays.stream(Category.values()).map(c -> new Ballot(c, isOpen() && canVote(playerId,c),
                        java.util.stream.Stream.concat(
                                suggested(c).stream().map(store::candidate).flatMap(java.util.Optional::stream)
                                        .filter(p -> permitted(c,p.id()))
                                        .filter(p -> settings.selfVoting() != SelfVoting.FORBIDDEN || p.id() != canonical(playerId)),
                                store.guestCandidates(settings.year(),c).stream()).toList())).toList(), store.votes(settings.year(),playerId));
    }
    public List<Candidate> search(long playerId, Category category, String query) {
        if (!canVote(playerId,category)) throw new AwardException(INELIGIBLE);
        var value = query == null ? "" : query.strip();
        if (value.length() < 2 || value.length() > 100) return List.of();
        var profiles = java.util.stream.Stream.concat(store.search(value).stream(),
                AwardAliases.matching(value).stream().map(store::candidate).flatMap(java.util.Optional::stream))
                .distinct().filter(p -> permitted(category,p.id()))
                .filter(p -> settings.selfVoting() != SelfVoting.FORBIDDEN || p.id() != canonical(playerId));
        var guests = store.guestCandidates(settings.year(),category).stream()
                .filter(p -> AwardAliases.matchesGuest(p,value));
        return java.util.stream.Stream.concat(profiles,guests).limit(50).toList();
    }
    @Transactional
    public Vote vote(long playerId, Category category, long candidateId, long version) {
        return vote(playerId,category,Long.valueOf(candidateId),null,version);
    }
    @Transactional
    public Vote vote(long playerId, Category category, Long candidateId, String guestKey, long version) {
        store.lockPlayer(playerId);
        if (!isOpen()) throw new AwardException(CLOSED);
        if (!canVote(playerId,category)) throw new AwardException(INELIGIBLE);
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
        if (!permitted(category,target) || store.candidate(target).isEmpty()) throw new AwardException(INVALID_CANDIDATE);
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
    private boolean canVote(long id, Category c) {
        return c != Category.WOMEN_PLAYER_YEAR || store.eligible(settings.year(),canonical(id),false);
    }
    private boolean permitted(Category c, long id) {
        if (canonical(id) != id) return false;
        return switch(c) {
            case STABILITY -> STABLE.contains(id);
            case OPPONENTS_NIGHTMARE -> id != 165;
            case WOMEN_PLAYER_YEAR -> store.eligible(settings.year(),id,true);
            case DREAM_PARTNER, FIRE_ON_COURT -> true;
        };
    }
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
