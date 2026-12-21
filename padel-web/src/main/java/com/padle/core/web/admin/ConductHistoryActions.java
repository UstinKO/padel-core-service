package com.padle.core.web.admin;

import com.padle.core.application.conduct.history.ConductSnapshots.RegistrationDifference;
import com.padle.core.application.conduct.history.ConductVersions.Version;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.Optional;

public interface ConductHistoryActions {
    Page page(long tournamentId, Optional<Long> version, Authentication authentication);

    Optional<String> restoreError(long tournamentId, long versionId, long expectedVersion,
                                  Authentication authentication);

    record Page(Tournament tournament, List<Version> versions, Optional<Preview> preview) {}

    record Tournament(Long id, String nombre) {}

    record Preview(Version version, long latestVersion, List<RegistrationDifference> registrationDifferences,
                   boolean activeRosterChanged, boolean cancelled, PlayoffSwap playoffSwap) {
        public boolean registrationsChanged() {
            return !registrationDifferences.isEmpty();
        }
    }

    record PlayoffSwap(Pair firstBefore, Pair secondBefore, Pair firstAfter, Pair secondAfter,
                       boolean rematchConfirmed) {}

    record Pair(Long matchId, Integer matchNumber, Integer court, Team first, Team second,
                Integer firstGames, Integer secondGames) {}

    record Team(Long id, Integer number, String name) {}
}
