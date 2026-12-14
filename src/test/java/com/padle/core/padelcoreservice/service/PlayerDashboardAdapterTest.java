package com.padle.core.padelcoreservice.service;

import com.padle.core.application.community.AsadoModels.Overview;
import com.padle.core.application.community.AsadoService;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.padelcoreservice.service.PlayerTournamentViews.PlayerDashboardTournaments;
import com.padle.core.web.player.PlayerDashboardReader.Dashboard;
import com.padle.core.web.player.PlayerDashboardReader.Redirect;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PlayerDashboardAdapterTest {
    private final PlayerProfiles profiles = mock(PlayerProfiles.class);
    private final PlayerTournamentViews tournaments = mock(PlayerTournamentViews.class);
    private final AsadoService asado = mock(AsadoService.class);
    private final ObjectMapper json = mock(ObjectMapper.class);
    private final PlayerPrincipal player = mock(PlayerPrincipal.class);
    private final PlayerDashboardAdapter adapter = new PlayerDashboardAdapter(profiles, tournaments, asado, json);

    @Test
    void readFailureRedirectsToPublicHome() {
        when(player.getId()).thenReturn(7L);
        when(tournaments.getHistoricalAndActiveTournamentsByPlayer(7L)).thenThrow(new IllegalStateException());

        assertThat(adapter.read(player)).isEqualTo(Redirect.LOAD_ERROR);
    }

    @Test
    void serializationFailureKeepsTheProfileAndUsesEmptyCollections() {
        var profile = mock(Profile.class);
        var activeIds = List.of(19L);
        when(player.getId()).thenReturn(7L);
        when(tournaments.getHistoricalAndActiveTournamentsByPlayer(7L))
                .thenReturn(new PlayerDashboardTournaments(List.of(), activeIds));
        when(tournaments.getVisibleTournamentsForPlayer(Set.of(19L))).thenReturn(List.of());
        when(profiles.findById(7L)).thenReturn(Optional.of(profile));
        when(asado.overview(7L)).thenReturn(new Overview(null, Optional.empty()));
        when(json.writeValueAsString(List.of())).thenReturn("[{}]");
        when(json.writeValueAsString(activeIds)).thenThrow(new IllegalArgumentException());

        assertThat(adapter.read(player)).isEqualTo(new Dashboard(profile, 1, false, "[]", "[]", "[]"));
    }
}
