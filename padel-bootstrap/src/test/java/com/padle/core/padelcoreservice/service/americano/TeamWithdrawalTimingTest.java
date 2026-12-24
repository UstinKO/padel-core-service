package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.persistence.conduct.americano.AmericanoTeam;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class TeamWithdrawalTimingTest {
    @Test
    void laterPaymentEditsDoNotMoveWithdrawalAndReactivationCancelsIt() {
        var team = AmericanoTeam.builder().build();
        team.setStatus(AmericanoPlayerStatus.NO_SHOW);
        var stopped = team.getWaitingStoppedAt();
        assertThat(stopped).isNotNull();
        team.setHasPaid(true);
        team.setAdminComment("Уточнение после снятия");
        team.setStatus(AmericanoPlayerStatus.NO_SHOW);
        assertThat(team.getWaitingStoppedAt()).isEqualTo(stopped);
        team.setStatus(AmericanoPlayerStatus.ACTIVE);
        assertThat(team.getWaitingStoppedAt()).isNull();
    }
}
