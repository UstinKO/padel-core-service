package com.padle.core.padelcoreservice.dto.conduct;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class FinishedResults {
    private FinishedResults() {}
    public enum Format { KING, AMERICANO, ROUND_ROBIN, PLAYOFF }
    public record Team(long id, String name) {}
    public record Match(long id, int round, String stage, Integer court, Long firstTeamId, Long secondTeamId,
                        String firstName, String secondName, Integer firstScore, Integer secondScore) {}
    public record Editor(long version, Format format, List<Team> teams, List<Match> matches) {}
    public record Change(long id, Long firstTeamId, Long secondTeamId, Integer firstScore, Integer secondScore) {}
    public record Correction(long expectedVersion, boolean confirmed, @NotNull @Size(max = 5000) List<@NotNull @Valid Change> matches) {}
    public record Saved(boolean success) {}
}
