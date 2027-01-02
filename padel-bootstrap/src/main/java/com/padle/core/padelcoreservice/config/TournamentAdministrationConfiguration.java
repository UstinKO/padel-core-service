package com.padle.core.padelcoreservice.config;

import com.padle.core.application.clubs.ClubAdminReadPort;
import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.application.registration.PairRosterChanges;
import com.padle.core.application.tournament.TournamentAdministration;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentEditing;
import com.padle.core.padelcoreservice.service.KingOfCourtService;
import com.padle.core.padelcoreservice.service.TournamentSocialDraftService.KingRanking;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class TournamentAdministrationConfiguration {
    @Bean
    TournamentAdministration tournamentAdministration(OwnerAccounts owners, ClubAdminReadPort clubs) {
        return new TournamentAdministration(owners, clubs);
    }

    @Bean
    KingRanking socialDraftKingRanking(KingOfCourtService king) {
        return king::getRanking;
    }

    @Bean
    TournamentEditing tournamentEditing(TournamentCardStore cards, PairRosterChanges roster) {
        return new TournamentEditing(cards, roster);
    }
}
