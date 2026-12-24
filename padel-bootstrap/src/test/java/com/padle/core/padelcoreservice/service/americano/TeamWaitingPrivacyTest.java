package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoTeamDto;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.time.LocalDateTime;
import static org.assertj.core.api.Assertions.assertThat;

class TeamWaitingPrivacyTest {
    @Test
    void sharedRankingAndLiveMatchCannotSerializeOrganizerMetrics() {
        var json = JsonMapper.builder().build();
        var team = AmericanoTeamDto.builder().id(1L).waitingSeconds(720L).maximumWaitingSeconds(1020)
                .totalWaitingSeconds(2220).waitingSince(LocalDateTime.of(2026, 11, 29, 14, 0)).build();
        var match = AmericanoMatchDto.builder().id(2L).team1WaitingSeconds(720L).team2WaitingSeconds(300L)
                .waitingMinutes(17L).build();
        assertThat(json.writeValueAsString(team)).doesNotContain("waitingSeconds", "maximumWaitingSeconds",
                "totalWaitingSeconds", "waitingSince");
        assertThat(json.writeValueAsString(match)).doesNotContain("team1WaitingSeconds", "team2WaitingSeconds", "waitingMinutes");
    }
}
