package com.padle.core.padelcoreservice.service;

import com.padle.core.application.community.AsadoService;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.security.PlayerPrincipal;
import com.padle.core.web.player.PlayerDashboardReader;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.Set;

@Component
@RequiredArgsConstructor
@Slf4j
public class PlayerDashboardAdapter implements PlayerDashboardReader {
    private final PlayerProfiles profiles;
    private final PlayerTournamentViews tournamentViews;
    private final AsadoService asado;
    private final ObjectMapper objectMapper;

    @Override
    @Timed(name = "player.dashboard.time", description = "Time taken to render player dashboard",
            tags = {"service=player", "operation=dashboard"})
    public Page read(Object principal) {
        if (!(principal instanceof PlayerPrincipal player)) {
            return principal instanceof Owner ? Redirect.ADMIN : Redirect.LOGIN;
        }
        try {
            var tournaments = tournamentViews.getHistoricalAndActiveTournamentsByPlayer(player.getId());
            var activeIds = tournaments.activeTournamentIds();
            var upcoming = tournamentViews.getVisibleTournamentsForPlayer(Set.copyOf(activeIds));
            var profile = profiles.findById(player.getId()).orElseThrow();
            boolean asadoHasSignup = asado.overview(player.getId()).signup().isPresent();
            try {
                return new Dashboard(profile, activeIds.size(), asadoHasSignup,
                        objectMapper.writeValueAsString(upcoming), objectMapper.writeValueAsString(tournaments.historical()),
                        objectMapper.writeValueAsString(activeIds));
            } catch (RuntimeException exception) {
                log.error("Error converting dashboard tournaments to JSON", exception);
                return new Dashboard(profile, activeIds.size(), asadoHasSignup, "[]", "[]", "[]");
            }
        } catch (RuntimeException exception) {
            log.error("Error loading dashboard for player {}", player.getId(), exception);
            return Redirect.LOAD_ERROR;
        }
    }
}
