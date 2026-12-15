package com.padle.core.padelcoreservice.config;

import com.padle.core.application.clubs.ClubAdminReadPort;
import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.application.tournament.TournamentAdministration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class TournamentAdministrationConfiguration {
    @Bean
    TournamentAdministration tournamentAdministration(OwnerAccounts owners, ClubAdminReadPort clubs) {
        return new TournamentAdministration(owners, clubs);
    }
}
