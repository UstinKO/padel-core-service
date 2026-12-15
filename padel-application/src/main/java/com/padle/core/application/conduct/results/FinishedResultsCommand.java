package com.padle.core.application.conduct.results;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamState;
import com.padle.core.application.conduct.playoff.TeamPlayoffWrites;
import com.padle.core.application.conduct.results.FinishedResults.Change;
import com.padle.core.application.conduct.results.FinishedResults.Editor;
import com.padle.core.application.conduct.results.FinishedResults.Format;
import com.padle.core.application.conduct.results.FinishedResults.Match;
import com.padle.core.engines.results.FinishedPlayoff;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Сохраняет результаты в транзакции вызывающего сценария проведения. */
public class FinishedResultsCommand {
    private final TeamPlayoffWrites storage;

    public FinishedResultsCommand(TeamPlayoffWrites storage) {
        this.storage = storage;
    }

    public void requireConfirmation(boolean confirmed, List<?> matches) {
        if (!confirmed || matches == null || matches.size() > 5000) {
            throw ConductCommandFailure.rejected("finished.results.confirm");
        }
    }

    public void correct(long tournamentId, Editor editor, List<Change> changes, Consumer<Change> correctScore) {
        var existing = editor.matches().stream().collect(Collectors.toMap(Match::id, Function.identity()));
        var submitted = changes.stream().map(Change::id).collect(Collectors.toSet());
        if (submitted.size() != changes.size() || !submitted.equals(existing.keySet())) {
            throw ConductCommandFailure.rejected("finished.results.matches");
        }

        if (editor.format() == Format.PLAYOFF) {
            replacePlayoff(tournamentId, changes);
            return;
        }
        for (var change : changes) {
            var old = existing.get(change.id());
            requireFixedTeams(old, change);
            if (editor.format() == Format.KING) {
                correctKing(old, change, correctScore);
            } else {
                correctAmericano(old, change, correctScore);
            }
        }
    }

    private void correctKing(Match old, Change change, Consumer<Change> correctScore) {
        if (!validScore(change) || change.firstScore() <= change.secondScore()) {
            throw ConductCommandFailure.rejected("finished.results.score");
        }
        if (!sameScores(old, change)) {
            correctScore.accept(change);
        }
    }

    private void correctAmericano(Match old, Change change, Consumer<Change> correctScore) {
        if (sameScores(old, change)) {
            return;
        }
        if (!validScore(change)) {
            throw ConductCommandFailure.rejected("finished.results.score");
        }
        var match = storage.match(change.id()).orElseThrow();
        var completedAt = match.getCompletedAt();
        correctScore.accept(change);
        if (completedAt != null) {
            match.setCompletedAt(completedAt);
        }
    }

    private void replacePlayoff(long tournamentId, List<Change> changes) {
        var matches = storage.matches(tournamentId).stream().filter(match -> match.getPlayoffStage() != null)
                .collect(Collectors.toMap(MatchState::getId, Function.identity()));
        var teams = storage.teams(tournamentId).stream()
                .collect(Collectors.toMap(TeamState::getId, Function.identity()));
        var places = playoffPlaces(matches, teams, changes);
        changes.forEach(change -> replaceMatch(matches.get(change.id()), change, teams));
        storage.saveMatches(List.copyOf(matches.values()));
        matches.values().stream().map(MatchState::getRound).distinct().forEach(round -> {
            round.setStatus(AmericanoRoundStatus.COMPLETED);
            storage.saveRound(round);
        });
        teams.values().forEach(team -> team.setCurrentPosition(null));
        teams.get(places.champion()).setCurrentPosition(1);
        teams.get(places.runnerUp()).setCurrentPosition(2);
        teams.values().forEach(storage::saveTeam);
    }

    private FinishedPlayoff.Places playoffPlaces(Map<Long, MatchState> matches, Map<Long, TeamState> teams,
                                                  List<Change> changes) {
        var bracket = changes.stream().map(change -> {
            if (!validScore(change) || change.firstTeamId() == null || change.secondTeamId() == null) {
                throw ConductCommandFailure.rejected("finished.results.score");
            }
            return new FinishedPlayoff.Match(change.id(), matches.get(change.id()).getPlayoffStage().ordinal(),
                    change.firstTeamId(), change.secondTeamId(), change.firstScore(), change.secondScore());
        }).toList();
        var allowedTeams = teams.values().stream().filter(team -> team.getStatus() != AmericanoPlayerStatus.NO_SHOW)
                .map(TeamState::getId).collect(Collectors.toSet());
        try {
            return FinishedPlayoff.validate(bracket, allowedTeams);
        } catch (IllegalArgumentException invalid) {
            throw ConductCommandFailure.rejected("finished.results.invalid_bracket");
        }
    }

    private void replaceMatch(MatchState match, Change change, Map<Long, TeamState> teams) {
        var first = teams.get(change.firstTeamId());
        var second = teams.get(change.secondTeamId());
        match.setTeam1Id(first.getId());
        match.setTeam2Id(second.getId());
        match.replaceTeam1Player1(first.getPlayer1());
        match.replaceTeam1Player2(first.getPlayer2());
        match.replaceTeam2Player1(second.getPlayer1());
        match.replaceTeam2Player2(second.getPlayer2());
        match.setTeam1Games(change.firstScore());
        match.setTeam2Games(change.secondScore());
        match.setTeam1Score(change.firstScore() > change.secondScore() ? 1 : 0);
        match.setTeam2Score(change.secondScore() > change.firstScore() ? 1 : 0);
        match.setStatus(AmericanoRoundStatus.COMPLETED);
        match.setPlayoffPairChanged(true);
        match.setPairingConfirmed(true);
        match.setNextMatchId(null);
        match.setNextMatchSlot(null);
        match.setNote(first.getDisplayName() + " vs " + second.getDisplayName());
    }

    private void requireFixedTeams(Match old, Change change) {
        if (!Objects.equals(old.firstTeamId(), change.firstTeamId())
                || !Objects.equals(old.secondTeamId(), change.secondTeamId())) {
            throw ConductCommandFailure.rejected("finished.results.matches");
        }
    }

    private boolean validScore(Change change) {
        return change.firstScore() != null && change.secondScore() != null
                && change.firstScore() >= 0 && change.secondScore() >= 0
                && change.firstScore() <= 1000 && change.secondScore() <= 1000;
    }

    private boolean sameScores(Match old, Change change) {
        return Objects.equals(old.firstScore(), change.firstScore())
                && Objects.equals(old.secondScore(), change.secondScore());
    }
}
