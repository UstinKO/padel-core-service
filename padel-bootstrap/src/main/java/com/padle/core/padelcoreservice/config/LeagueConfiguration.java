package com.padle.core.padelcoreservice.config;

import com.padle.core.application.identity.PlayerDirectory;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.league.LeagueOperations;
import com.padle.core.application.league.LeagueOperationsStore;
import com.padle.core.application.league.LeagueService;
import com.padle.core.application.league.LeagueStore;
import com.padle.core.application.league.LeagueTelegramMembership;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.Optional;

@Configuration(proxyBeanMethods = false)
@Import(LeagueTelegramMembership.class)
class LeagueConfiguration {
    @Bean
    LeagueService leagueService(LeagueStore store, LeagueService.PublishedGames announcements,
            PlayerDirectory directory, PlayerProfiles profiles,
            @Value("${app.league.score-entry-account-id}") long scoreEntryAccountId,
            @Value("${app.league.roster-owner-id}") long rosterOwnerId,
            @Value("${app.league.player-self-service-enabled:false}") boolean playerSelfService) {
        return new LeagueService(store, announcements, directory, profiles, scoreEntryAccountId, rosterOwnerId,
                playerSelfService);
    }

    @Bean
    LeagueOperations leagueOperations(LeagueOperationsStore store, LeagueStore leagueStore,
            LeagueService league, LeagueTelegramProperties routes, PlayerTelegramConnections connections,
            LeagueOperations.Messages messages, @Value("${app.league.operations.enabled}") boolean enabled,
            @Value("${app.league.operations.reports-enabled}") boolean reports) {
        return new LeagueOperations(store, leagueStore, league,
                division -> routes.destinations().containsKey(division) ? routes.destination(division) : Optional.empty(),
                connections, messages, enabled, reports);
    }
}
