package com.padle.core.web.admin;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.Authentication;

import java.util.List;

public interface FinishedResultsActions {
    void checkAccess(Long tournamentId, Authentication authentication);

    Editor editor(Long tournamentId, Authentication authentication);

    void save(Long tournamentId, CorrectionRequest correction, Authentication authentication);

    record Editor(long version, String format, List<Team> teams, List<Match> matches) {}

    record Team(long id, String name) {}

    record Match(long id, int round, String stage, Integer court, Long firstTeamId, Long secondTeamId,
                 String firstName, String secondName, Integer firstScore, Integer secondScore) {}

    record CorrectionRequest(long expectedVersion, boolean confirmed,
                             @NotNull @Size(max = 5000) List<@NotNull @Valid Change> matches) {}

    record Change(long id, Long firstTeamId, Long secondTeamId, Integer firstScore, Integer secondScore) {}

    final class Conflict extends RuntimeException {
        public Conflict(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
