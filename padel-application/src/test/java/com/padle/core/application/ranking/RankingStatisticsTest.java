package com.padle.core.application.ranking;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RankingStatisticsTest {

    @Test
    void matchCalculatesPointsForTheRoundAndCountsOnlyCompletedSets() {
        var score = new ClassicMatchScore(4, 6, 2, 4, 6, null, null);
        var previous = new RankingStatistics(1450, 7, 1, 3, 2, 8, 6, "C8");

        assertThat(previous.afterMatch(score, true))
                .isEqualTo(new RankingStatistics(1620, 8, 1, 4, 2, 9, 7, "C7"));
        assertThat(previous.afterMatch(score, false))
                .isEqualTo(new RankingStatistics(1475, 8, 1, 3, 3, 9, 7, "C8"));
    }

    @Test
    void tiedSetCountsForPointsAndPreservesBothSetCounters() {
        var score = new ClassicMatchScore(5, 6, 2, 6, 3, 4, 4);
        var initial = RankingStatistics.initial();

        assertThat(initial.afterMatch(score, true))
                .isEqualTo(new RankingStatistics(1070, 1, 0, 1, 0, 2, 0, "C9"));
        assertThat(initial.afterMatch(score, false))
                .isEqualTo(new RankingStatistics(1025, 1, 0, 0, 1, 0, 2, "C9"));
    }
}
