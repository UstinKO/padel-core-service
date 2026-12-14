package com.padle.core.application.tournament;

import com.padle.core.application.identity.PlayerProfiles.Profile;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

public interface TournamentEmailReminders {
    List<Candidate> individualCandidates(LocalDateTime startInclusive, LocalDateTime endExclusive);

    List<Candidate> pairCandidates(LocalDateTime startInclusive, LocalDateTime endExclusive);

    List<Recipient> confirmedRecipients(long tournamentId);

    void markIndividualSent(long tournamentId, LocalDateTime sentAt);

    void markPairSent(long tournamentId, LocalDateTime sentAt);

    record Candidate(Long id, Long clubId, String name, TournamentType type, LocalTime startTime) {}

    record Recipient(Profile player, Profile partner, Long pairBookedBy, Long mainPlayerId) {}
}
