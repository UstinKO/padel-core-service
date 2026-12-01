package com.padle.core.padelcoreservice.service.americano;

import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class TeamWaitingTest {
    private final LocalDateTime base = LocalDateTime.of(2026, 11, 28, 14, 0);

    @Test
    void queueDoesNotResetWaitAndActualStartStopsIt() {
        var first = new TeamWaiting.Interval(1, base, base.plusMinutes(20), false);
        var queued = new TeamWaiting.Interval(2, null, null, false);
        var waiting = TeamWaiting.calculate(List.of(first, queued), base.plusMinutes(35));
        assertThat(waiting.currentSeconds()).isEqualTo(900);
        var second = new TeamWaiting.Interval(2, base.plusMinutes(37), base.plusMinutes(57), false);
        var after = TeamWaiting.calculate(List.of(first, second), base.plusMinutes(61));
        assertThat(after.currentSeconds()).isEqualTo(240);
        assertThat(after.maximumSeconds()).isEqualTo(1020);
        assertThat(after.totalSeconds()).isEqualTo(1260);
    }

    @Test
    void legacyUnknownTimeIsNotInventedAndEliminatedTeamDoesNotKeepWaiting() {
        assertThat(TeamWaiting.calculate(List.of(new TeamWaiting.Interval(1, base, null, false)), base.plusHours(1))
                .currentSeconds()).isNull();
        assertThat(TeamWaiting.calculate(List.of(new TeamWaiting.Interval(1, base, base.plusMinutes(20), true)), base.plusHours(1))
                .totalSeconds()).isZero();
    }

    @Test
    void firstWaitStartsAtLaterOfAttendanceAndPlannedTime() {
        var before = new TeamWaiting.Context(base.minusMinutes(30), base, null, true, true);
        var match = new TeamWaiting.Interval(1, base.plusMinutes(12), base.plusMinutes(35), false);
        assertThat(TeamWaiting.calculate(before, List.of(match), base.plusMinutes(35)).firstSeconds()).isEqualTo(720);
        var late = new TeamWaiting.Context(base.plusMinutes(10), base, null, true, true);
        assertThat(TeamWaiting.calculate(late, List.of(new TeamWaiting.Interval(1, base.plusMinutes(15), null, false)),
                base.plusMinutes(30)).firstSeconds()).isEqualTo(300);
        var early = TeamWaiting.calculate(before, List.of(), base.minusMinutes(10));
        assertThat(early.state()).isEqualTo("before_start");
        assertThat(early.currentSeconds()).isNull();
        assertThat(early.totalSeconds()).isZero();
    }

    @Test
    void eachPauseAndCurrentContributeExactlyOnceAndDirectByeDoesNotInventMatch() {
        var context = new TeamWaiting.Context(base.minusMinutes(30), base, null, true, true);
        var first = new TeamWaiting.Interval(1, base.plusMinutes(12), base.plusMinutes(35), false);
        var second = new TeamWaiting.Interval(2, base.plusMinutes(52), base.plusMinutes(72), false);
        var qf = new TeamWaiting.Interval(3, null, null, false, "QUARTER_FINAL");
        var wait = TeamWaiting.calculate(context, List.of(first, second, qf), base.plusMinutes(80));
        assertThat(wait.firstSeconds()).isEqualTo(12 * 60);
        assertThat(wait.intervals()).extracting(TeamWaiting.Pause::seconds).containsExactly(720L, 1020L, 480L);
        assertThat(wait.totalSeconds()).isEqualTo(37 * 60);
        assertThat(wait.maximumSeconds()).isEqualTo(17 * 60);
        assertThat(wait.currentSeconds()).isEqualTo(8 * 60);
        assertThat(wait.complete()).isTrue();
        var started = new TeamWaiting.Interval(3, base.plusMinutes(85), null, false, "QUARTER_FINAL");
        var playing = TeamWaiting.calculate(context, List.of(first, second, started), base.plusMinutes(95));
        assertThat(playing.state()).isEqualTo("playing");
        assertThat(playing.currentSeconds()).isNull();
        assertThat(playing.totalSeconds()).isEqualTo(42 * 60);
    }

    @Test
    void unknownAttendanceAndMissingHistoricalStartAreExplicitlyIncomplete() {
        var context = new TeamWaiting.Context(null, base, null, true, true);
        var first = new TeamWaiting.Interval(1, base, base.plusMinutes(20), false);
        var historical = new TeamWaiting.Interval(2, null, base.plusMinutes(50), false);
        var wait = TeamWaiting.calculate(context, List.of(first, historical), base.plusMinutes(55));
        assertThat(wait.firstSeconds()).isNull();
        assertThat(wait.complete()).isFalse();
        assertThat(wait.totalSeconds()).isEqualTo(300);
        assertThat(wait.intervals().get(1).seconds()).isNull();
    }

    @Test
    void tournamentFinishAndEliminationStopFurtherAccumulation() {
        var finished = new TeamWaiting.Context(base, base, base.plusMinutes(40), true, false);
        var first = new TeamWaiting.Interval(1, base.plusMinutes(5), base.plusMinutes(20), false);
        var atFinish = TeamWaiting.calculate(finished, List.of(first), base.plusHours(2));
        var later = TeamWaiting.calculate(finished, List.of(first), base.plusHours(3));
        assertThat(atFinish.totalSeconds()).isEqualTo(25 * 60);
        assertThat(later).isEqualTo(atFinish);
        assertThat(later.currentSeconds()).isNull();
        assertThat(later.state()).isEqualTo("finished");
        var lost = new TeamWaiting.Interval(2, base.plusMinutes(30), base.plusMinutes(50), true, "QUARTER_FINAL");
        var eliminated = TeamWaiting.calculate(new TeamWaiting.Context(base, base, null, true, true),
                List.of(first, lost), base.plusHours(2));
        assertThat(eliminated.totalSeconds()).isEqualTo(15 * 60);
        assertThat(eliminated.currentSeconds()).isNull();
        assertThat(eliminated.state()).isEqualTo("finished");
    }
    @Test
    void missingHistoricalWithdrawalTimeDoesNotCreateAnEverGrowingPause() {
        var context = new TeamWaiting.Context(base, base, null, true, false);
        var first = new TeamWaiting.Interval(1, base.plusMinutes(5), base.plusMinutes(20), false);
        var wait = TeamWaiting.calculate(context, List.of(first), base.plusHours(2));
        assertThat(wait.totalSeconds()).isEqualTo(300);
        assertThat(wait.complete()).isFalse();
        assertThat(wait.intervals().get(1).seconds()).isNull();
        assertThat(TeamWaiting.calculate(context, List.of(first), base.plusHours(3))).isEqualTo(wait);
    }
    @Test
    void historicalCompletedMatchWithoutEndTimeIsUnknownAndNotStillOnCourt() {
        var context = new TeamWaiting.Context(base, base, null, true, true);
        var legacy = new TeamWaiting.Interval(1, base.plusMinutes(5), null, false, "QUALIFICATION", true);
        var wait = TeamWaiting.calculate(context, List.of(legacy), base.plusHours(2));
        assertThat(wait.state()).isEqualTo("unknown");
        assertThat(wait.currentSeconds()).isNull();
        assertThat(wait.complete()).isFalse();
        assertThat(wait.firstSeconds()).isEqualTo(300);
        assertThat(TeamWaiting.calculate(context, List.of(legacy), base.plusHours(3))).isEqualTo(wait);
    }
}
