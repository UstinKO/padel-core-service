package com.padle.core.application.community;

import com.padle.core.application.community.AwardModels.*;
import static com.padle.core.application.community.AwardModels.Category.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;


class AwardServiceTest {
    private final Memory store = new Memory();
    private final Instant now = Instant.parse("2026-12-04T20:00:00Z");
    private final AwardService service = service(true,now.plusSeconds(3600),SelfVoting.FORBIDDEN);
    private AwardService service(boolean open,Instant end,SelfVoting self) {
        return new AwardService(store,new Settings(2026,226,open,end,self),Clock.fixed(now,ZoneOffset.UTC));
    }
    private void candidate(long id) { store.people.put(id,new Candidate(id,"Player "+id)); }
    @Test void resultsShowZeroCandidatesGuestsAndAllPositiveLeaders() {
        candidate(208); candidate(38); candidate(219);
        var guest = new Candidate(null, "Nikita Khvostikov", "nikita-khvostikov");
        store.guests = List.of(guest);
        store.counts = List.of(new CandidateCount(DREAM_PARTNER, store.people.get(208L), 2),
                new CandidateCount(DREAM_PARTNER, store.people.get(38L), 2), new CandidateCount(DREAM_PARTNER, guest, 1));
        var result = service.results();
        assertThat(result.year()).isEqualTo(2026);
        assertThat(result.open()).isTrue();
        assertThat(result.updatedAt()).isEqualTo(now);
        assertThat(result.categories()).extracting(CategoryResult::category).containsExactly(Category.values());
        var partners = result.categories().get(2);
        assertThat(partners.totalVotes()).isEqualTo(5);
        assertThat(partners.candidates()).extracting(RankedCandidate::votes).containsExactly(2L, 2L, 1L, 0L);
        assertThat(partners.candidates()).filteredOn(RankedCandidate::leader)
                .extracting(row -> row.candidate().id()).containsExactlyInAnyOrder(208L, 38L);
        assertThat(partners.candidates().get(2).candidate()).isEqualTo(guest);
        assertThat(store.voteReads).isZero();
        assertThat(store.saved).isEmpty();
    }
    @Test void emptyResultsHaveNoLeadersAndRemainReadableAfterClosing() {
        candidate(208);
        var closed = service(true, now, SelfVoting.FORBIDDEN).results();
        assertThat(closed.open()).isFalse();
        assertThat(closed.categories()).allSatisfy(category -> {
            assertThat(category.totalVotes()).isZero();
            assertThat(category.candidates()).noneMatch(RankedCandidate::leader);
        });
    }
    @Test void resultsCombineOnlyTheAgreedAliasAndKeepEqualNamesSeparate() {
        candidate(174); candidate(383);
        var first = new Candidate(900, "Same name");
        var second = new Candidate(901, "Same name");
        store.counts = List.of(new CandidateCount(STABILITY, store.people.get(383L), 2),
                new CandidateCount(STABILITY, store.people.get(174L), 1),
                new CandidateCount(STABILITY, first, 1), new CandidateCount(STABILITY, second, 1));
        var result = service.results().categories().get(0);
        assertThat(result.totalVotes()).isEqualTo(5);
        assertThat(result.candidates()).extracting(row -> row.candidate().id()).containsExactly(174L, 900L, 901L);
        assertThat(result.candidates()).extracting(RankedCandidate::votes).containsExactly(3L, 1L, 1L);
    }
    @Test void publicCandidatesShareTheCurrentListsWithoutReadingPersonalVotes() {
        candidate(208);candidate(174);candidate(383);
        store.guests=List.of(new Candidate(null,"Nikita Khvostikov","nikita-khvostikov"));
        store.suggested.put(DREAM_PARTNER,new LinkedHashMap<>(Map.of(208L,store.people.get(208L),174L,store.people.get(174L),383L,store.people.get(383L))));
        var publicBallots=service.publicBallots();
        assertThat(publicBallots).extracting(PublicBallot::category).containsExactly(Category.values());
        var partners=publicBallots.stream().filter(ballot -> ballot.category()==DREAM_PARTNER).findFirst().orElseThrow().suggestions();
        assertThat(partners).extracting(Candidate::name).contains("Player 208","Player 174","Nikita Khvostikov").doesNotContain("Player 383");
        assertThat(partners.stream().filter(candidate -> Long.valueOf(208).equals(candidate.id()))).hasSize(1);
        assertThat(store.voteReads).isZero();
        assertThat(store.saved).isEmpty();
        assertThat(service.overview(208).ballots().stream().filter(ballot -> ballot.category()==DREAM_PARTNER).findFirst().orElseThrow().suggestions())
                .extracting(Candidate::id).doesNotContain(208L);
    }
    @Test void closedByDefaultAndInvalidOpeningFailsFast() {
        assertThatThrownBy(()->service(false,null,SelfVoting.UNDECIDED).vote(10,DREAM_PARTNER,208,0)).hasMessage("CLOSED");
        assertThatThrownBy(()->new Settings(2026,226,true,null,SelfVoting.ALLOWED)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new Settings(2026,226,true,now,SelfVoting.UNDECIDED)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->service(true,now,SelfVoting.ALLOWED).vote(10,DREAM_PARTNER,208,0)).hasMessage("CLOSED");
        assertThat(store.saved).isEmpty();
    }
    @Test void initialListsDoNotRestrictTheChoiceInAnyCategory() {
        candidate(165); candidate(208);
        service.vote(10,STABILITY,208,0);
        service.vote(10,OPPONENTS_NIGHTMARE,165,0);
        assertThat(store.saved).extracting(Vote::category).containsExactly(STABILITY,OPPONENTS_NIGHTMARE);
    }
    @Test void retryDoesNotIncrementAndStaleDifferentVoteCannotOverwrite() {
        candidate(208);candidate(38);
        var previous = new Vote(DREAM_PARTNER,208,"Max",2);
        store.existing=List.of(previous);
        assertThat(service.vote(10,DREAM_PARTNER,208,0)).isSameAs(previous);
        assertThatThrownBy(()->service.vote(10,DREAM_PARTNER,38,1)).hasMessage("VERSION_CONFLICT");
        service.vote(10,DREAM_PARTNER,38,2);assertThat(store.saved).containsExactly(new Vote(DREAM_PARTNER,38,"Player 38",3));
    }
    @Test void everyPlayerCanVoteInTheWomenCategoryWithoutAnEligibilityRegistry() {
        candidate(174);
        service.vote(10,WOMEN_PLAYER_YEAR,383,0);assertThat(store.saved).extracting(Vote::candidateId).containsExactly(174L);
        assertThat(service.overview(10).ballots()).allMatch(Ballot::available);
    }
    @Test void ownVotePolicyAndNonexistentProfilesAreEnforced() {
        candidate(10);
        assertThatThrownBy(()->service.vote(10,DREAM_PARTNER,10,0)).hasMessage("SELF_VOTE");
        service(true,now.plusSeconds(1),SelfVoting.ALLOWED).vote(10,DREAM_PARTNER,10,0);
        assertThat(store.saved).extracting(Vote::candidateId).containsExactly(10L);
        assertThatThrownBy(()->service.vote(10,DREAM_PARTNER,9999999,0)).hasMessage("INVALID_CANDIDATE");
    }
    @Test void everyCategorySearchesAllProfilesWithoutCanonicalDuplicates() {
        store.results=List.of(new Candidate(165,"Nikita"),new Candidate(383,"Samanta duplicate"),new Candidate(208,"Max"),new Candidate(208,"Max renamed"));
        for (var category:Category.values()) {
            assertThat(service.search(10,category,"max")).extracting(Candidate::id).containsExactly(165L,208L);
        }
        assertThat(service.search(10,DREAM_PARTNER,"x")).isEmpty();
        assertThat(store.suggested).isEmpty();
    }
    @Test void savedCandidateBecomesSharedAndSurvivesChangingTheVoteWithoutDuplicates() {
        candidate(902);candidate(903);
        var first=service.vote(10,STABILITY,902,0);
        store.existing=List.of(first);
        service.vote(10,STABILITY,903,1);
        assertThat(service.overview(11).ballots().stream().filter(b->b.category()==STABILITY).findFirst().orElseThrow().suggestions())
                .extracting(Candidate::id).containsExactly(902L,903L);
        store.existing=List.of();
        service.vote(12,STABILITY,902,0);
        assertThat(store.suggestions(2026,STABILITY)).hasSize(2);
        assertThat(store.suggestions(2026,DREAM_PARTNER)).isEmpty();
        assertThatThrownBy(()->service.vote(10,STABILITY,9999999,0)).hasMessage("INVALID_CANDIDATE");
        assertThat(store.suggestions(2026,STABILITY)).hasSize(2);
    }
    @Test void approvedPublicAliasesResolveOnlyToAnExistingProfile() {
        candidate(219);
        assertThat(service.search(10,DREAM_PARTNER,"Берегайлова")).extracting(Candidate::id).containsExactly(219L);
        assertThat(service.search(10,DREAM_PARTNER,"any_pryanik")).extracting(Candidate::id).containsExactly(219L);
        assertThat(service.search(10,DREAM_PARTNER,"Хвостиков")).isEmpty();
    }
    @Test void overviewOnlyReadsOwnVotesAndProposalsAreValidated() {
        var mine=new Vote(FIRE_ON_COURT,169,"Anatolii",1);
        store.existing=List.of(mine);
        assertThat(service.overview(10).votes()).containsExactly(mine);
        assertThatThrownBy(()->service.propose(10," ")).hasMessage("INVALID_PROPOSAL");
        assertThatThrownBy(()->service.propose(10,"x".repeat(1501))).hasMessage("INVALID_PROPOSAL");
        service.propose(10,"  My idea  ");assertThat(store.proposal).isEqualTo("My idea");
    }
    @Test void approvedGuestCandidateAppearsWithoutCreatingAProfileAndRemainsInItsCategory() {
        store.guests=List.of(new Candidate(null,"Nikita Khvostikov","nikita-khvostikov"));
        assertThat(service.overview(10).ballots().stream().filter(b->b.category()==DREAM_PARTNER).findFirst().orElseThrow().suggestions())
                .extracting(Candidate::guestCandidateKey).contains("nikita-khvostikov");
        assertThat(service.search(10,DREAM_PARTNER,"Хвостиков")).extracting(Candidate::guestCandidateKey).containsExactly("nikita-khvostikov");
        assertThat(service.search(10,DREAM_PARTNER,"XBOCTUKOB")).hasSize(1);
        var vote=service.vote(10,DREAM_PARTNER,null,"nikita-khvostikov",0);
        assertThat(vote.candidateId()).isNull();assertThat(vote.guestCandidateKey()).isEqualTo("nikita-khvostikov");
        assertThat(store.people).isEmpty();
        assertThatThrownBy(()->service.vote(10,FIRE_ON_COURT,null,"nikita-khvostikov",0)).hasMessage("INVALID_CANDIDATE");
        assertThatThrownBy(()->service.vote(10,DREAM_PARTNER,null,"made-up-person",0)).hasMessage("INVALID_CANDIDATE");
        assertThatThrownBy(()->service.vote(10,DREAM_PARTNER,208L,"nikita-khvostikov",0)).hasMessage("INVALID_CANDIDATE");
        assertThatThrownBy(()->service.vote(10,DREAM_PARTNER,null,null,0)).hasMessage("INVALID_CANDIDATE");
    }
    @Test void guestRetryAndChangingBetweenProfileAndGuestPreserveOneVersionedVote() {
        candidate(208);store.guests=List.of(new Candidate(null,"Nikita Khvostikov","nikita-khvostikov"));
        var previous=new Vote(DREAM_PARTNER,null,"Nikita Khvostikov",2,"nikita-khvostikov");store.existing=List.of(previous);
        assertThat(service.vote(10,DREAM_PARTNER,null,"nikita-khvostikov",0)).isSameAs(previous);
        assertThatThrownBy(()->service.vote(10,DREAM_PARTNER,208L,null,1)).hasMessage("VERSION_CONFLICT");
        assertThat(service.vote(10,DREAM_PARTNER,208L,null,2).version()).isEqualTo(3);
        store.existing=List.of(new Vote(DREAM_PARTNER,208,"Player 208",3));
        assertThat(service.vote(10,DREAM_PARTNER,null,"nikita-khvostikov",3).version()).isEqualTo(4);
    }
    @Test void agreedDeadlineClosesExactlyAt2359BuenosAires() {
        var deadline=ZonedDateTime.of(2026,12,26,23,59,0,0,ZoneId.of("America/Argentina/Buenos_Aires")).toInstant();
        assertThat(deadline).isEqualTo(Instant.parse("2026-12-27T02:59:00Z"));
        store.guests=List.of(new Candidate(null,"Nikita Khvostikov","nikita-khvostikov"));
        var settings=new Settings(2026,226,true,deadline,SelfVoting.FORBIDDEN);
        var before=new AwardService(store,settings,Clock.fixed(deadline.minusSeconds(1),ZoneOffset.UTC));
        assertThat(before.vote(10,DREAM_PARTNER,null,"nikita-khvostikov",0).version()).isEqualTo(1);
        var after=new AwardService(store,settings,Clock.fixed(deadline,ZoneOffset.UTC));
        assertThatThrownBy(()->after.vote(10,DREAM_PARTNER,null,"nikita-khvostikov",0)).hasMessage("CLOSED");
    }
    @Test void breakdownKeepsDistinctVotersAndReconcilesCanonicalAndGuestChoices() {
        candidate(174); candidate(383);
        var guest = new Candidate(null, "Guest", "nikita-khvostikov");
        store.details = List.of(new VoteDetail(10, "Same name", store.people.get(383L), now),
                new VoteDetail(11, "Same name", store.people.get(174L), now),
                new VoteDetail(12, "Third voter", guest, now));
        store.counts = List.of(new CandidateCount(DREAM_PARTNER, store.people.get(383L), 1),
                new CandidateCount(DREAM_PARTNER, store.people.get(174L), 1),
                new CandidateCount(DREAM_PARTNER, guest, 1));
        var result = service.voteBreakdown(DREAM_PARTNER);
        assertThat(result.reconciled()).isTrue();
        assertThat(result.voterCount()).isEqualTo(3);
        assertThat(result.votes()).extracting(VoteDetail::voterId).containsExactly(10L, 11L, 12L);
        assertThat(result.votes()).extracting(vote -> vote.candidate().id()).containsExactly(174L, 174L, null);
        assertThat(result.result().totalVotes()).isEqualTo(3);
        assertThat(result.updatedAt()).isEqualTo(now);
    }
    @Test void breakdownDetectsWrongCandidateCountsEvenWhenTheTotalsMatch() {
        candidate(208); candidate(38);
        store.counts = List.of(new CandidateCount(STABILITY, store.people.get(208L), 2));
        store.details = List.of(new VoteDetail(10, "First", store.people.get(208L), now),
                new VoteDetail(11, "Second", store.people.get(38L), now));
        assertThat(service.voteBreakdown(STABILITY).reconciled()).isFalse();
        store.details = List.of(new VoteDetail(10, "First", store.people.get(208L), now),
                new VoteDetail(10, "First", store.people.get(208L), now));
        assertThat(service.voteBreakdown(STABILITY).reconciled()).isFalse();
    }
    @Test void emptyBreakdownRemainsReadableAfterClosing() {
        var result = service(true, now, SelfVoting.FORBIDDEN).voteBreakdown(STABILITY);
        assertThat(result.reconciled()).isTrue();
        assertThat(result.voterCount()).isZero();
        assertThat(result.votes()).isEmpty();
    }
    private static class Memory implements AwardStore {
        List<VoteDetail> details = List.of();
        public List<VoteDetail> voteDetails(int year, Category category) { return details; }
        int voteReads;
        List<CandidateCount> counts = List.of();
        final Map<Long,Candidate> people=new HashMap<>();
        final Set<Long> voters=new HashSet<>(),candidates=new HashSet<>();
        final List<Vote> saved=new ArrayList<>();
        final Map<Category,Map<Long,Candidate>> suggested=new HashMap<>();
        List<Vote> existing=List.of();List<Candidate> results=List.of(),guests=List.of();String proposal;
        public List<Candidate> guestCandidates(int year,Category c) { return c==DREAM_PARTNER?guests:List.of(); }
        public Vote saveGuest(int year,long id,Category c,String key,long version) {
            var guest=guests.stream().filter(g->key.equals(g.guestCandidateKey())).findFirst().orElseThrow();
            var vote=new Vote(c,null,guest.name(),version,key);saved.add(vote);return vote;
        }
        public void lockPlayer(long id) {}
        public Optional<Candidate> candidate(long id) {return Optional.ofNullable(people.get(id));}
        public List<Candidate> search(String q) {return results;}
        public List<Candidate> suggestions(int year,Category c) {return List.copyOf(suggested.getOrDefault(c,Map.of()).values());}
        public List<Vote> votes(int year,long id) {voteReads++;return existing;}
        public List<CandidateCount> counts(int year) { return counts; }
        public Vote save(int year,long id,Category c,long target,long version) {
            suggested.computeIfAbsent(c,key->new LinkedHashMap<>()).putIfAbsent(target,people.get(target));
            var v=new Vote(c,target,people.get(target).name(),version);saved.add(v);return v;
        }
        public boolean eligible(int year,long id,boolean c) {return (c?candidates:voters).contains(id);}
        public List<Eligibility> eligibility(int year) {return List.of();}
        public void eligibility(int year,long id,boolean v,boolean c,long actor) {}
        public long propose(int year,long id,String text) {proposal=text;return 1;}
        public List<Proposal> proposals(int year) {return List.of();}
    }
}
