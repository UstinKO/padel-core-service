package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.persistence.tournament.TournamentRegistration;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class TeamArrivalSourceTest {
    @Test
    void pairReadyUsesLastPresenceSaveAndRepeatedSaveDoesNotChangeIt() {
        var first = TournamentRegistration.builder().build();
        var second = TournamentRegistration.builder().build();
        first.setAttended(true);
        var original = first.getAttendedAt();
        assertThat(first.pairReadyAt(second)).isNull();
        second.setAttended(true);
        var ready = first.pairReadyAt(second);
        assertThat(ready).isEqualTo(second.getAttendedAt());
        first.setAttended(true);
        second.setAttended(true);
        assertThat(first.getAttendedAt()).isEqualTo(original);
        assertThat(first.pairReadyAt(second)).isEqualTo(ready);
        second.setAttended(false);
        assertThat(first.pairReadyAt(second)).isNull();
        second.setAttended(true);
        assertThat(first.pairReadyAt(second)).isAfterOrEqualTo(ready);
    }

    @Test
    void guestAndHistoricalPresenceDoNotInventAnImportTimestamp() {
        var row = TournamentRegistration.builder().attended(true).partnerAttended(true).build();
        row.setAttended(true);
        row.setPartnerAttended(true);
        assertThat(row.pairReadyAt(null)).isNull();
        row.setAttended(false);
        row.setPartnerAttended(false);
        row.setAttended(true);
        row.setPartnerAttended(true);
        assertThat(row.pairReadyAt(null)).isEqualTo(row.getPartnerAttendedAt());
    }
}
