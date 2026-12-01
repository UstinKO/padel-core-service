package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.application.tournament.TournamentStatus;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class TeamWaitingClosedEventTest {
    @Test
    void unknownCancellationTimeDoesNotBecomeNowOnEveryRead() {
        var start = LocalDateTime.of(2026, 11, 29, 14, 0);
        var event = Tournament.builder().estado(TournamentStatus.CANCELADO).teamWaitingStartAt(start).build();
        var team = AmericanoTeam.builder().id(1L).tournament(event).attended(true).readyAt(start).build();
        var earlier = TeamQualificationScheduling.waiting(team, List.of(), start.plusHours(2));
        var later = TeamQualificationScheduling.waiting(team, List.of(), start.plusHours(3));
        assertThat(later).isEqualTo(earlier);
        assertThat(later.currentSeconds()).isNull();
        assertThat(later.firstSeconds()).isNull();
        assertThat(later.complete()).isFalse();
        assertThat(later.state()).isEqualTo("finished");
    }
}
