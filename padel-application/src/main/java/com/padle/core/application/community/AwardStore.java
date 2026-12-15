package com.padle.core.application.community;

import com.padle.core.application.community.AwardModels.*;
import java.util.List;
import java.util.Optional;

public interface AwardStore {
    void lockPlayer(long playerId);
    Optional<Candidate> candidate(long playerId);
    List<Candidate> search(String query);
    List<Candidate> suggestions(int year, Category category);
    List<Candidate> guestCandidates(int year, Category category);
    Vote saveGuest(int year, long voterId, Category category, String guestKey, long version);
    List<Vote> votes(int year, long voterId);
    List<CandidateCount> counts(int year);
    List<VoteDetail> voteDetails(int year, Category category);
    Vote save(int year, long voterId, Category category, long candidateId, long version);
    boolean eligible(int year, long playerId, boolean candidate);
    List<Eligibility> eligibility(int year);
    void eligibility(int year, long playerId, boolean voter, boolean candidate, long actorId);
    long propose(int year, long playerId, String text);
    List<Proposal> proposals(int year);
}
