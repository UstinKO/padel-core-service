package com.padle.core.application.identity;

import com.padle.core.application.identity.PlayerProfiles.Profile;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface PlayerDirectory {

    Page page(String number, String size, List<String> sort);

    List<Profile> newestFirst(Optional<Long> ownerId);

    Set<Long> playerIdsWithRegistrations();

    List<Profile> partnerCandidates(String query, long tournamentId, long excludeId,
                                    String phoneDigits, String telegramQuery);

    List<Profile> rosterCandidates(String query, String phoneDigits, String telegramQuery);

    List<Profile> activePlayers(String query, int limit);

    record Page(List<Profile> content, int number, int size, long offset,
                long totalElements, int totalPages, boolean sorted) {}
}
