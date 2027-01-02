package com.padle.core.padelcoreservice.config;

import com.padle.core.application.registration.IndividualRegistrationCommand;
import com.padle.core.application.registration.PairMembershipCommand;
import com.padle.core.application.registration.PairProposalResponses;
import com.padle.core.application.registration.PairRegistrationCommand;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.TournamentCardStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class RegistrationCommandConfiguration {
    @Bean
    IndividualRegistrationCommand individualRegistrationCommand(TournamentRegistrations registrations) {
        return new IndividualRegistrationCommand(registrations);
    }

    @Bean
    PairRegistrationCommand pairRegistrationCommand(TournamentCardStore tournaments,
                                                    TournamentRegistrations registrations,
                                                    PairRegistrations pairs, PairProposalResponses proposalResponses) {
        return new PairRegistrationCommand(tournaments, registrations, pairs, proposalResponses);
    }

    @Bean
    PairMembershipCommand pairMembershipCommand(PairRegistrations pairs) {
        return new PairMembershipCommand(pairs);
    }
}
