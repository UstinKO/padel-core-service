package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.engines.roundrobin.RoundRobinSchedule;
import com.padle.core.application.conduct.americano.RoundRobinScoringMode;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.roundrobin.RoundRobinStorage.Match;
import com.padle.core.application.roundrobin.RoundRobinStorage.Round;
import com.padle.core.application.roundrobin.RoundRobinStorage.Team;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.model.enums.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class RoundRobinRulesTest {
    @Test
    void existingGeneratorSchedulesEveryOpponentOnceForEvenAndOddFields() {
        for (int count = 2; count <= 16; count++) {
            for (int courts = 1; courts <= 5; courts++) {
                var rounds = RoundRobinSchedule.rounds(count, courts);
                var seen = new HashSet<String>();
                for (var round : rounds) {
                    assertThat(round.size()).isBetween(1, courts);
                    var busy = new HashSet<Integer>();
                    for (var pair : round) {
                        assertThat(pair.first()).isNotEqualTo(pair.second());
                        assertThat(busy.add(pair.first())).isTrue();
                        assertThat(busy.add(pair.second())).isTrue();
                        assertThat(seen.add(Math.min(pair.first(), pair.second()) + ":" + Math.max(pair.first(), pair.second()))).isTrue();
                    }
                }
                assertThat(seen).hasSize(count * (count - 1) / 2);
            }
        }
    }

    @Test
    void setAllowsExactlySixToZeroThroughSixToFive() {
        var match = match(RoundRobinScoringMode.SETS);
        for (int a = -1; a <= 8; a++) for (int b = -1; b <= 8; b++) {
            final int first = a, second = b;
            boolean valid = Math.max(a, b) == 6 && Math.min(a, b) >= 0 && Math.min(a, b) <= 5;
            if (valid) assertThatCode(() -> RoundRobinRules.validateScore(match, first, second)).doesNotThrowAnyException();
            else assertThatThrownBy(() -> RoundRobinRules.validateScore(match, first, second)).isInstanceOf(InvalidStateException.class);
        }
    }

    @Test
    void pointCircleAllowsDrawButPlacementNeedsWinner() {
        var match = match(RoundRobinScoringMode.POINTS);
        RoundRobinRules.validateScore(match, 16, 16);
        assertThatThrownBy(() -> RoundRobinRules.validateScore(match, 18, 15)).isInstanceOf(InvalidStateException.class);
        match.getRound().setPhase(TournamentPhase.PLACEMENT);
        match.setPlacementStart(1);
        assertThatThrownBy(() -> RoundRobinRules.validateScore(match, 16, 16)).isInstanceOf(InvalidStateException.class);
        RoundRobinRules.validateScore(match, 18, 14);
    }

    @Test
    void setsPrioritizeWinsWhilePointsPrioritizePointsAndCorrectionRevertsStats() {
        var first = team(1);
        var second = team(2);
        RoundRobinRules.apply(first, 6, 0, RoundRobinScoringMode.SETS, 1);
        RoundRobinRules.apply(second, 5, 6, RoundRobinScoringMode.SETS, 1);
        RoundRobinRules.apply(second, 5, 6, RoundRobinScoringMode.SETS, 1);
        assertThat(List.of(first, second).stream().sorted(RoundRobinRules.order(RoundRobinScoringMode.SETS)).toList()).containsExactly(first, second);
        assertThat(List.of(first, second).stream().sorted(RoundRobinRules.order(RoundRobinScoringMode.POINTS)).toList()).containsExactly(second, first);
        RoundRobinRules.apply(first, 6, 0, RoundRobinScoringMode.SETS, -1);
        assertThat(first.getMatchesPlayed()).isZero();
        assertThat(first.getGamesWon()).isZero();
        assertThat(first.getSetsWon()).isZero();
        assertThat(first.getTotalScore()).isZero();
    }

    private Team team(int n) {
        return Team.builder().id((long) n).teamNumber(n).build();
    }

    private Match match(RoundRobinScoringMode mode) {
        return Match.builder().round(Round.builder().scoringMode(mode).pointsPerMatch(32).build()).build();
    }
}
