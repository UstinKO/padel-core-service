package com.padle.core.application.roundrobin;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.americano.RoundRobinScoringMode;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.roundrobin.RoundRobinStorage.Match;
import com.padle.core.application.roundrobin.RoundRobinStorage.Round;
import com.padle.core.application.roundrobin.RoundRobinStorage.Team;

import java.util.Objects;

/** Правила SETS и POINTS для круговых и дополнительных матчей. */
public final class RoundRobinScoring {
    private RoundRobinScoring() {
    }

    public static RoundRobinScoringMode mode(Round round) {
        return Objects.requireNonNullElse(round.getScoringMode(), RoundRobinScoringMode.POINTS);
    }

    public static boolean additional(Match match) {
        return match.getRound().getPhase() == TournamentPhase.PLACEMENT;
    }

    public static void validateScore(Match match, int first, int second) {
        if (first < 0 || second < 0) fail("score");
        if (mode(match.getRound()) == RoundRobinScoringMode.SETS) {
            if (Math.max(first, second) != 6 || Math.min(first, second) > 5) fail("set_score");
        } else if ((long) first + second != match.getRound().getPointsPerMatch()) {
            fail("points_score");
        }
        if (additional(match) && match.getPlacementStart() != null && first == second) fail("draw");
    }

    public static void apply(Team team, int scored, int conceded, RoundRobinScoringMode mode, int direction) {
        team.setPointsScored(team.getPointsScored() + direction * scored);
        team.setPointsConceded(team.getPointsConceded() + direction * conceded);
        team.setTotalScore(team.getTotalScore() + direction * scored);
        team.setMatchesPlayed(team.getMatchesPlayed() + direction);
        if (scored > conceded) {
            team.setMatchesWon(team.getMatchesWon() + direction);
        } else if (scored < conceded || mode != RoundRobinScoringMode.POINTS) {
            team.setMatchesLost(team.getMatchesLost() + direction);
        } else {
            team.setMatchesDrawn(team.getMatchesDrawn() + direction);
        }
        if (mode != RoundRobinScoringMode.POINTS) {
            team.setGamesWon(team.getGamesWon() + direction * scored);
            team.setGamesLost(team.getGamesLost() + direction * conceded);
            if (scored > conceded) {
                team.setSetsWon(team.getSetsWon() + direction);
            } else {
                team.setSetsLost(team.getSetsLost() + direction);
            }
        }
    }

    static void fail(String reason) {
        throw ConductCommandFailure.rejected("round_robin.error." + reason);
    }
}
