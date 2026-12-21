package com.padle.core.padelcoreservice.config;

import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Event;
import com.padle.core.application.conduct.kingofcourt.KingOfCourtConduct.Run;
import com.padle.core.padelcoreservice.controller.admin.AdminKingOfCourtController;
import com.padle.core.padelcoreservice.controller.view.KingOfCourtViewController;
import com.padle.core.web.conduct.kingofcourt.KingOfCourtStateDTO;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ui.ExtendedModelMap;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AnalyticsKingTrafficTest {
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void publicAndAdminRoutesCarryTheParentTournamentFlag(boolean test) {
        var parent = new Event(999L, "", false, test, null, null, null);
        var king = new Run();
        king.setId(7L);
        king.setTournament(parent);
        var conduct = mock(KingOfCourtConduct.class);
        when(conduct.run(7L)).thenReturn(Optional.of(king));
        when(conduct.viewRun(999L)).thenReturn(Optional.of(king));
        var service = mock(KingOfCourtService.class);
        when(service.getCurrentState(7L)).thenReturn(KingOfCourtStateDTO.builder().tournamentId(999L).build());
        var controller = new KingOfCourtViewController(conduct, service);
        var admin = new AdminKingOfCourtController(service, conduct,
                mock(TournamentAccessService.class), mock(TournamentConductHistory.class));
        var byKing = new ExtendedModelMap();
        var byParent = new ExtendedModelMap();
        var adminModel = new ExtendedModelMap();
        controller.viewKingOfCourtByKingId(7L, byKing, null);
        controller.viewKingOfCourt(999L, byParent, null);
        admin.viewTournament(7L, adminModel, null);
        assertThat(byKing.get("analyticsTestTournament")).isEqualTo(test);
        assertThat(byParent.get("analyticsTestTournament")).isEqualTo(test);
        assertThat(byKing.get("tournamentId")).isEqualTo(999L);
        assertThat(adminModel.get("analyticsTestTournament")).isEqualTo(test);
    }
}
