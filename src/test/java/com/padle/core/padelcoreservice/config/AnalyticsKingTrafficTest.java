package com.padle.core.padelcoreservice.config;

import com.padle.core.padelcoreservice.controller.admin.AdminKingOfCourtController;
import com.padle.core.padelcoreservice.controller.view.KingOfCourtViewController;
import com.padle.core.padelcoreservice.dto.KingOfCourtStateDTO;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.conduct.TournamentConductHistory;
import com.padle.core.persistence.tournament.Tournament;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourt;
import com.padle.core.persistence.conduct.kingofcourt.TournamentKingOfCourtRepository;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ui.ExtendedModelMap;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AnalyticsKingTrafficTest {
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void publicAndAdminRoutesCarryTheParentTournamentFlag(boolean test) {
        var parent = Tournament.builder().id(999L).testTournament(test).build();
        var king = new TournamentKingOfCourt();
        king.setId(7L);
        king.setTournament(parent);
        var repository = mock(TournamentKingOfCourtRepository.class);
        when(repository.findById(7L)).thenReturn(Optional.of(king));
        when(repository.findAllByTournamentIdAndIsActiveTrue(999L)).thenReturn(List.of(king));
        var service = mock(KingOfCourtService.class);
        when(service.getCurrentState(7L)).thenReturn(KingOfCourtStateDTO.builder().tournamentId(999L).build());
        var controller = new KingOfCourtViewController(repository, service);
        var admin = new AdminKingOfCourtController(service, repository,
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
