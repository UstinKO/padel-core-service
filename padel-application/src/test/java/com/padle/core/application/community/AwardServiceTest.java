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
    @Test void closedByDefaultAndInvalidOpeningFailsFast() {
        assertThatThrownBy(()->service(false,null,SelfVoting.UNDECIDED).vote(10,DREAM_PARTNER,208,0)).hasMessage("CLOSED");
        assertThatThrownBy(()->new Settings(2026,226,true,null,SelfVoting.ALLOWED)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new Settings(2026,226,true,now,SelfVoting.UNDECIDED)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->service(true,now,SelfVoting.ALLOWED).vote(10,DREAM_PARTNER,208,0)).hasMessage("CLOSED");
        assertThat(store.saved).isEmpty();
    }
    @Test void oneCategoryHasFixedCandidatesAndNightmareExclusionDoesNotSpread() {
        candidate(165); candidate(208);
        assertThatThrownBy(()->service.vote(10,STABILITY,208,0)).hasMessage("INVALID_CANDIDATE");
        assertThatThrownBy(()->service.vote(10,OPPONENTS_NIGHTMARE,165,0)).hasMessage("INVALID_CANDIDATE");
        service.vote(10,STABILITY,165,0);service.vote(10,DREAM_PARTNER,165,0);
        assertThat(store.saved).extracting(Vote::category).containsExactly(STABILITY,DREAM_PARTNER);
    }
    @Test void retryDoesNotIncrementAndStaleDifferentVoteCannotOverwrite() {
        candidate(208);candidate(38);
        var previous = new Vote(DREAM_PARTNER,208,"Max",2);
        store.existing=List.of(previous);
        assertThat(service.vote(10,DREAM_PARTNER,208,0)).isSameAs(previous);
        assertThatThrownBy(()->service.vote(10,DREAM_PARTNER,38,1)).hasMessage("VERSION_CONFLICT");
        service.vote(10,DREAM_PARTNER,38,2);assertThat(store.saved).containsExactly(new Vote(DREAM_PARTNER,38,"Player 38",3));
    }
    @Test void womenNeedExplicitVerifiedVoterAndCandidateRegardlessOfLevel() {
        candidate(174);
        assertThatThrownBy(()->service.vote(10,WOMEN_PLAYER_YEAR,174,0)).hasMessage("INELIGIBLE");
        store.voters.add(10L);
        assertThatThrownBy(()->service.vote(10,WOMEN_PLAYER_YEAR,174,0)).hasMessage("INVALID_CANDIDATE");
        store.candidates.add(174L);
        service.vote(10,WOMEN_PLAYER_YEAR,383,0);assertThat(store.saved).extracting(Vote::candidateId).containsExactly(174L);
    }
    @Test void ownVotePolicyAndNonexistentProfilesAreEnforced() {
        candidate(10);
        assertThatThrownBy(()->service.vote(10,DREAM_PARTNER,10,0)).hasMessage("SELF_VOTE");
        service(true,now.plusSeconds(1),SelfVoting.ALLOWED).vote(10,DREAM_PARTNER,10,0);
        assertThat(store.saved).extracting(Vote::candidateId).containsExactly(10L);
        assertThatThrownBy(()->service.vote(10,DREAM_PARTNER,9999999,0)).hasMessage("INVALID_CANDIDATE");
    }
    @Test void searchOnlyReturnsPermittedExistingProfilesAndNeverCanonicalDuplicates() {
        store.results=List.of(new Candidate(165,"Nikita"),new Candidate(383,"Samanta duplicate"),new Candidate(208,"Max"));
        assertThat(service.search(10,OPPONENTS_NIGHTMARE," ni ")).extracting(Candidate::id).containsExactly(208L);
        assertThat(service.search(10,DREAM_PARTNER,"x")).isEmpty();
        assertThatThrownBy(()->service.search(10,WOMEN_PLAYER_YEAR,"ni")).hasMessage("INELIGIBLE");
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
    private static class Memory implements AwardStore {
        final Map<Long,Candidate> people=new HashMap<>();
        final Set<Long> voters=new HashSet<>(),candidates=new HashSet<>();
        final List<Vote> saved=new ArrayList<>();
        List<Vote> existing=List.of();List<Candidate> results=List.of(),guests=List.of();String proposal;
        public List<Candidate> guestCandidates(int year,Category c) { return c==DREAM_PARTNER?guests:List.of(); }
        public Vote saveGuest(int year,long id,Category c,String key,long version) {
            var guest=guests.stream().filter(g->key.equals(g.guestCandidateKey())).findFirst().orElseThrow();
            var vote=new Vote(c,null,guest.name(),version,key);saved.add(vote);return vote;
        }
        public void lockPlayer(long id) {}
        public Optional<Candidate> candidate(long id) {return Optional.ofNullable(people.get(id));}
        public List<Candidate> search(String q) {return results;}
        public List<Vote> votes(int year,long id) {return existing;}
        public Vote save(int year,long id,Category c,long target,long version) {
            var v=new Vote(c,target,people.get(target).name(),version);saved.add(v);return v;
        }
        public boolean eligible(int year,long id,boolean c) {return (c?candidates:voters).contains(id);}
        public List<Eligibility> eligibility(int year) {return List.of();}
        public void eligibility(int year,long id,boolean v,boolean c,long actor) {}
        public long propose(int year,long id,String text) {proposal=text;return 1;}
        public List<Proposal> proposals(int year) {return List.of();}
    }
}
