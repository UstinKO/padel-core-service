package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.PairTournamentRegistration;
import com.padle.core.application.registration.ManagedPairs;
import com.padle.core.application.registration.RosterParticipants;
import com.padle.core.application.registration.SoloRoster;
import com.padle.core.application.registration.SoloRosterCommands;
import com.padle.core.application.registration.SoloRosterPlayers;
import com.padle.core.integrations.email.SoloRosterMail;
import com.padle.core.padelcoreservice.util.AfterCommit;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@Import({SoloRosterCommands.class, SoloRosterPlayers.class, ManagedPairs.class, RosterParticipants.class})
class SoloRosterConfiguration {
    @Bean
    SoloRosterCommands.OperationJson soloRosterOperationJson(ObjectMapper json) {
        return new SoloRosterCommands.OperationJson() {
            public String encode(Object value) { return json.writeValueAsString(value); }
            public SoloRoster.Result decodeResult(String value) { return json.readValue(value, SoloRoster.Result.class); }
        };
    }

    @Bean
    SoloRosterMail soloRosterMail(PairTournamentRegistration.Notices notices, EmailService email) {
        return new SoloRosterMail(notices, email, (row, event, kind) ->
                GuestPartnerNotice.forward(email, row.getPlayer(), row.getPartner(), row.getPairBookedBy(),
                        row.getMainPlayerId(), event, kind), AfterCommit::run);
    }
}
