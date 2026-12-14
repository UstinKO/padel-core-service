package com.padle.core.application.community;

import java.time.Instant;
import java.util.List;

public final class AwardModels {
    private AwardModels() {}
    public enum Category { STABILITY, OPPONENTS_NIGHTMARE, DREAM_PARTNER, WOMEN_PLAYER_YEAR, FIRE_ON_COURT }
    public enum SelfVoting { UNDECIDED, ALLOWED, FORBIDDEN }
    public record Settings(int year, long tournamentId, boolean open, Instant closesAt, SelfVoting selfVoting) {
        public Settings {
            if (open && (closesAt == null || selfVoting == SelfVoting.UNDECIDED))
                throw new IllegalArgumentException("Voting requires an agreed deadline and self-voting policy");
        }
    }
    public record Candidate(Long id, String name, String guestCandidateKey) {
        public Candidate(long id, String name) { this(id, name, null); }
    }
    public record Vote(Category category, Long candidateId, String candidateName, long version, String guestCandidateKey) {
        public Vote(Category category, long candidateId, String candidateName, long version) {
            this(category, candidateId, candidateName, version, null);
        }
    }
    public record Ballot(Category category, boolean available, List<Candidate> suggestions) {}
    public record PublicBallot(Category category, List<Candidate> suggestions) {}
    public record CandidateCount(Category category, Candidate candidate, long votes) {}
    public record RankedCandidate(Candidate candidate, long votes, boolean leader) {}
    public record CategoryResult(Category category, long totalVotes, List<RankedCandidate> candidates) {}
    public record Results(int year, boolean open, Instant closesAt, Instant updatedAt, List<CategoryResult> categories) {}
    public record VoteDetail(long voterId, String voterName, Candidate candidate, Instant updatedAt) {}
    public record VoteBreakdown(int year, Instant updatedAt, CategoryResult result, long voterCount,
                                boolean reconciled, List<VoteDetail> votes) {}
    public record Overview(int year, boolean open, Instant closesAt, SelfVoting selfVoting,
                           List<Ballot> ballots, List<Vote> votes) {}
    public record Eligibility(long playerId, String name, boolean voter, boolean candidate) {}
    public record Proposal(long id, long playerId, String name, String text, Instant createdAt) {}
}
